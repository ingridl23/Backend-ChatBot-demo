package com.chat.demo.service.rag.impl;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.chat.demo.llm.EmptyLlmResponseException;
import com.chat.demo.llm.LlmExecutor;
import com.chat.demo.llm.LlmOptionsResolver;
import com.chat.demo.llm.LlmProvider;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.core.io.FileSystemResource;
import org.springframework.data.domain.Pageable;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chat.demo.config.RagProperties;
import com.chat.demo.exception.ConflictException;
import com.chat.demo.guardrail.Guardrails;

import com.chat.demo.dto.ChatRequest;
import com.chat.demo.dto.ChatResponse;
import com.chat.demo.dto.ChatStreamEvent;
import com.chat.demo.exception.LlmUnavailableException;
import com.chat.demo.model.Area;
import com.chat.demo.model.DocumentChunk;
import com.chat.demo.model.DocumentStored;
import com.chat.demo.dto.AISettingsRequest;
import com.chat.demo.repository.DocumentChunkRepository;
import com.chat.demo.repository.DocumentRepository;
import com.chat.demo.service.rag.AISettingsService;
import com.chat.demo.service.rag.ConversationMemoryService;
import com.chat.demo.service.rag.QueryLogService;
import com.chat.demo.service.rag.RagService;
import com.chat.demo.model.QueryOutcome;
import org.springframework.ai.chat.metadata.Usage;

import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SynchronousSink;
import reactor.core.scheduler.Schedulers;
import com.chat.demo.exception.ResourceNotFoundException;

@Service
@RequiredArgsConstructor
public class RagServiceImpl implements RagService {

    private static final Logger log = LoggerFactory.getLogger(RagServiceImpl.class);

    // --- Campos inyectados por constructor (RequiredArgsConstructor) ---
    private final VectorStore vectorStore;
    private final DocumentRepository documentRepository;
    private final DocumentChunkRepository chunkRepository;
    private final AISettingsService aiSettingsService;
    private final ConversationMemoryService conversationMemory;
    private final LlmOptionsResolver llmOptionsResolver;
    private final LlmExecutor llmExecutor;
    private final Guardrails guardrails;
    private final RagProperties ragProperties;
    private final QueryLogService queryLogService;

    // --- Constantes de retrieval ---
    private static final int MAX_CHUNKS = 5;
    private static final int MAX_CHUNKS_PER_DOCUMENT = 2;
    // En modo vectorial se piden más candidatos que MAX_CHUNKS para poder limitar por documento.
    private static final int VECTOR_CANDIDATES = MAX_CHUNKS * 3;

    private static final Set<String> STOPWORDS = Set.of(
            "de", "la", "que", "el", "en", "y", "a", "los", "del", "se", "las", "por", "un",
            "para", "con", "no", "una", "su", "al", "lo", "como", "mas", "pero", "sus", "le",
            "ya", "o", "este", "si", "porque", "esta", "entre", "cuando", "muy", "sin", "sobre",
            "tambien", "me", "hasta", "hay", "donde", "quien", "desde", "todo", "nos", "durante",
            "todos", "uno", "les", "ni", "contra", "otros", "ese", "eso", "ante", "ellos", "esto",
            "mi", "antes", "algunos", "unos", "yo", "otro", "otras", "otra", "tanto", "esa",
            "estos", "mucho", "quienes", "nada", "muchos", "cual", "poco", "ella", "estar",
            "estas", "algunas", "algo", "nosotros", "mis", "tu", "te", "ti", "tus", "ellas",
            "esos", "esas", "es", "son", "fue", "ser", "han", "ha", "the", "and", "for", "are",
            "was", "were"
    );

    // ===================== INGESTA =====================

    // Transaccional: si falla el embedding (modo VECTOR) no quedan chunks a medias, y
    // DocumentServiceImpl.upload() borra el documento y el archivo.
    @Override
    @Transactional
    public void ingestDocument(Long documentId) {
        DocumentStored document = documentRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));

        Path path = Paths.get(document.getFilePath());
        log.info("Ingesting document id={}, path={}, exists={}", documentId, path.toAbsolutePath(), Files.exists(path));

        PagePdfDocumentReader reader =
                new PagePdfDocumentReader(new FileSystemResource(path.toAbsolutePath()));

        List<Document> pieces = new TokenTextSplitter().apply(reader.read());

        List<DocumentChunk> chunks = new ArrayList<>();
        for (int i = 0; i < pieces.size(); i++) {
            chunks.add(DocumentChunk.builder()
                    .document(document)
                    .content(pieces.get(i).getText())
                    .chunkIndex(i)
                    .embeddingId("doc_" + document.getId() + "_chunk_" + i)
                    .build());
        }
        chunkRepository.saveAll(chunks);

        if (ragProperties.vectorEnabled()) {
            vectorStore.add(toVectorDocuments(document, chunks));
            log.info("Document id={} embedded: {} chunks", documentId, chunks.size());
        }
    }

    // Regenera vector_store para los documentos de una organización a partir de sus chunks
    // guardados (sin volver a leer los PDF). Se usa al pasar a modo VECTOR o al cambiar de
    // modelo de embeddings.
    // Transaccional (no readOnly: los borrados de vector_store van por la misma conexión) para
    // poder leer las áreas de cada documento, que son lazy y open-in-view está apagado.
    @Override
    @Transactional
    public int reindexVectors(Long organizationId) {
        if (!ragProperties.vectorEnabled()) {
            throw new ConflictException("Semantic retrieval is disabled (app.rag.retrieval-mode=KEYWORD)");
        }
        int total = 0;
        for (DocumentStored document : documentRepository.findByOrganizationId(organizationId)) {
            List<DocumentChunk> chunks = chunkRepository.findByDocumentIdOrderByChunkIndexAsc(document.getId());
            vectorStore.delete(new FilterExpressionBuilder().eq("documentId", document.getId()).build());
            if (!chunks.isEmpty()) {
                vectorStore.add(toVectorDocuments(document, chunks));
                total += chunks.size();
            }
        }
        log.info("vector_store reindexed for organizationId={}: {} chunks", organizationId, total);
        return total;
    }

    // Los metadatos identifican el chunk. El permiso por área NO se toma de acá (podría quedar
    // desactualizado si se editan las áreas del documento): searchByVector filtra por los
    // documentIds que la base permite en ese momento. areaIds queda solo como dato informativo.
    private static List<Document> toVectorDocuments(DocumentStored document, List<DocumentChunk> chunks) {
        List<Long> areaIds = document.getAreas() == null ? List.of()
                : document.getAreas().stream().map(Area::getId).toList();
        return chunks.stream().map(chunk -> {
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("organizationId", document.getOrganization().getId());
            metadata.put("documentId", document.getId());
            metadata.put("chunkIndex", chunk.getChunkIndex());
            metadata.put("embeddingId", chunk.getEmbeddingId());
            metadata.put("fileName", document.getFileName());
            metadata.put("areaIds", areaIds);
            return new Document(chunk.getContent(), metadata);
        }).toList();
    }

    // ===================== RETRIEVAL =====================

    @Override
    public List<Document> searchRelevantChunks(String question, Long organizationId, Long areaId) {
        if (ragProperties.vectorEnabled()) {
            try {
                return searchByVector(question, organizationId, areaId);
            } catch (RuntimeException e) {
                // Proveedor de embeddings caído o mal configurado: el chat sigue funcionando
                // con el retrieval por palabras clave en vez de devolver un error.
                log.warn("Vector search failed ({}), falling back to keyword retrieval", e.getMessage());
            }
        }
        return searchByKeyword(question, organizationId, areaId);
    }

    List<Document> searchByVector(String question, Long organizationId, Long areaId) {
        List<Long> allowedDocumentIds = areaId == null
                ? documentRepository.findIdsByOrganizationGlobalOnly(organizationId)
                : documentRepository.findIdsByOrganizationAndAreaOrGlobal(organizationId, areaId);
        if (allowedDocumentIds.isEmpty()) {
            return List.of();
        }
        List<Document> candidates = vectorStore.similaritySearch(SearchRequest.builder()
                .query(question)
                .topK(VECTOR_CANDIDATES)
                .similarityThreshold(ragProperties.similarityThreshold())
                .filterExpression(scopeFilter(organizationId, allowedDocumentIds))
                .build());
        if (candidates == null || candidates.isEmpty()) {
            // Sin resultados puede ser que ningún chunk pase el umbral (respuesta correcta: no
            // hay contexto) o que los documentos no estén indexados. En el segundo caso se usa el
            // retrieval por palabras clave para que el bot no quede sin documentos hasta que
            // alguien reindexe.
            if (documentRepository.countIndexedChunks(allowedDocumentIds) == 0) {
                log.warn("vector_store has no embeddings for the documents of organizationId={}: "
                        + "using keyword retrieval. Run POST /api/documents/reindex-vectors", organizationId);
                return searchByKeyword(question, organizationId, areaId);
            }
            return List.of();
        }
        // Ya vienen ordenados por similitud: se limita a MAX_CHUNKS_PER_DOCUMENT por documento
        // para que un solo PDF no ocupe todo el contexto.
        Map<String, Integer> perDocument = new HashMap<>();
        List<Document> selected = new ArrayList<>();
        for (Document doc : candidates) {
            String documentKey = String.valueOf(doc.getMetadata().get("documentId"));
            if (perDocument.merge(documentKey, 1, Integer::sum) <= MAX_CHUNKS_PER_DOCUMENT) {
                selected.add(doc);
            }
            if (selected.size() == MAX_CHUNKS) {
                break;
            }
        }
        return selected;
    }

    static Filter.Expression scopeFilter(Long organizationId, List<Long> allowedDocumentIds) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        return b.and(
                b.eq("organizationId", organizationId),
                b.in("documentId", allowedDocumentIds.toArray()))
                .build();
    }

    // --- Por palabras clave ---

    private String normalize(String text) {
        String withoutAccents = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return withoutAccents.toLowerCase(Locale.ROOT);
    }

    private List<String> extractKeywords(String question) {
        if (question == null || question.isBlank()) {
            return List.of();
        }
        return Arrays.stream(normalize(question).split("[^a-z0-9]+"))
                .filter(w -> w.length() >= 3)
                .filter(w -> !STOPWORDS.contains(w))
                .distinct()
                .toList();
    }

    private int scoreChunk(DocumentChunk chunk, List<String> keywords) {
        String normalizedContent = normalize(chunk.getContent());
        int score = 0;
        for (String keyword : keywords) {
            if (normalizedContent.contains(keyword)) {
                score++;
            }
        }
        return score;
    }

    private List<DocumentChunk> roundRobinPick(List<List<DocumentChunk>> groupsByDocument, int maxTotal,
            int maxPerDocument) {
        List<DocumentChunk> result = new ArrayList<>();
        for (int round = 0; round < maxPerDocument && result.size() < maxTotal; round++) {
            for (List<DocumentChunk> group : groupsByDocument) {
                if (result.size() >= maxTotal) break;
                if (round < group.size()) {
                    result.add(group.get(round));
                }
            }
        }
        return result;
    }

    private List<DocumentChunk> selectDiverse(List<DocumentChunk> candidates, int maxTotal, int maxPerDocument) {
        Map<Long, List<DocumentChunk>> byDocument = candidates.stream()
                .sorted(Comparator.comparing(DocumentChunk::getChunkIndex))
                .collect(Collectors.groupingBy(c -> c.getDocument().getId(), LinkedHashMap::new,
                        Collectors.toList()));
        return roundRobinPick(new ArrayList<>(byDocument.values()), maxTotal, maxPerDocument);
    }

    private List<DocumentChunk> selectByKeywordRelevance(List<DocumentChunk> candidates, List<String> keywords,
            int maxTotal, int maxPerDocument) {
        Map<DocumentChunk, Integer> scores = new LinkedHashMap<>();
        for (DocumentChunk chunk : candidates) {
            int score = scoreChunk(chunk, keywords);
            if (score > 0) {
                scores.put(chunk, score);
            }
        }
        if (scores.isEmpty()) {
            return selectDiverse(candidates, maxTotal, maxPerDocument);
        }
        Map<Long, List<DocumentChunk>> byDocument = scores.keySet().stream()
                .collect(Collectors.groupingBy(c -> c.getDocument().getId(), LinkedHashMap::new,
                        Collectors.toList()));
        byDocument.values().forEach(chunks -> chunks.sort(
                Comparator.comparingInt((DocumentChunk c) -> scores.get(c)).reversed()
                        .thenComparing(DocumentChunk::getChunkIndex)));
        List<List<DocumentChunk>> documentGroups = new ArrayList<>(byDocument.values());
        documentGroups.sort(Comparator.comparingInt((List<DocumentChunk> g) -> scores.get(g.get(0))).reversed());
        return roundRobinPick(documentGroups, maxTotal, maxPerDocument);
    }

    List<Document> searchByKeyword(String question, Long organizationId, Long areaId) {
        List<DocumentChunk> candidates = areaId == null
                ? chunkRepository.findByOrganizationGlobalOnly(organizationId, Pageable.unpaged())
                : chunkRepository.findByOrganizationAndAreaOrGlobal(organizationId, areaId, Pageable.unpaged());
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<String> keywords = extractKeywords(question);
        List<DocumentChunk> selected = keywords.isEmpty()
                ? selectDiverse(candidates, MAX_CHUNKS, MAX_CHUNKS_PER_DOCUMENT)
                : selectByKeywordRelevance(candidates, keywords, MAX_CHUNKS, MAX_CHUNKS_PER_DOCUMENT);
        return selected.stream()
                .map(chunk -> new Document(chunk.getContent()))
                .toList();
    }

    @Override
    public String buildContext(List<Document> docs) {
        return docs.stream()
                .map(Document::getText)
                .collect(Collectors.joining("\n"));
    }

    // Configuración activa del área (o la de la organización), con las instrucciones del
    // administrador de la organización sumadas a las del área; null si no hay ninguna.
    private AISettingsRequest resolveSettings(Long organizationId, Long areaId) {
        try {
            return aiSettingsService.getChatSettings(organizationId, areaId);
        } catch (ResourceNotFoundException e) {
            log.debug("No hay AISettings activo para organizationId={}, areaId={}, se usan los valores por defecto",
                    organizationId, areaId);
            return null;
        }
    }

    // Las reglas de la plataforma (Guardrails) envuelven siempre a la personalidad configurada.
    private String resolveSystemPrompt(AISettingsRequest settings) {
        return settings == null
                ? guardrails.systemPrompt(null, null)
                : guardrails.systemPrompt(settings.getSystemPrompt(), settings.getAdminInstructions());
    }

    // Una pregunta bloqueada no llega al modelo ni se guarda en el historial.
    private Guardrails.Verdict checkInput(ChatRequest request) {
        Guardrails.Verdict verdict = guardrails.checkQuestion(request.getQuestion());
        if (!verdict.allowed()) {
            log.warn("Guardrail: question blocked ({}) organizationId={} userId={} conversationId={}",
                    verdict.reason(), request.getOrganizationId(), request.getUserId(), request.getConversationId());
        }
        return verdict;
    }

    private void logLeak(Long conversationId, ChatRequest request) {
        log.warn("Guardrail: answer leaking internal instructions replaced organizationId={} userId={} conversationId={}",
                request.getOrganizationId(), request.getUserId(), conversationId);
    }

    private void logModerated(Long conversationId, ChatRequest request, Guardrails.Verdict verdict) {
        log.warn("Guardrail: answer rejected by moderation ({}) organizationId={} userId={} conversationId={}",
                verdict.reason(), request.getOrganizationId(), request.getUserId(), conversationId);
    }

    // ===================== REGISTRO DE CONSULTAS (estadísticas) =====================

    // Una fila en query_logs por pregunta; QueryLogService.record nunca lanza excepción.
    private void recordQuery(ChatRequest request, Long conversationId, QueryOutcome outcome, String provider,
                             String model, Usage usage, int chunksFound, long startedNanos) {
        queryLogService.record(new QueryLogService.Entry(request.getOrganizationId(), request.getAreaId(),
                request.getUserId(), conversationId, request.getQuestion(), outcome, provider, model,
                usage != null ? usage.getPromptTokens() : null, usage != null ? usage.getCompletionTokens() : null,
                chunksFound, (System.nanoTime() - startedNanos) / 1_000_000));
    }

    // Respondida, pero sin ningún fragmento de documento como contexto.
    private static QueryOutcome answeredOutcome(List<Document> docs) {
        return docs.isEmpty() ? QueryOutcome.NO_CONTEXT : QueryOutcome.ANSWERED;
    }

    // Uso informado por el proveedor; los proveedores que no lo informan devuelven 0 (EmptyUsage).
    static Usage usageOf(org.springframework.ai.chat.model.ChatResponse response) {
        if (response == null || response.getMetadata() == null) {
            return null;
        }
        Usage usage = response.getMetadata().getUsage();
        if (usage == null) {
            return null;
        }
        boolean reported = (usage.getPromptTokens() != null && usage.getPromptTokens() > 0)
                || (usage.getCompletionTokens() != null && usage.getCompletionTokens() > 0);
        return reported ? usage : null;
    }

    // Texto de un fragmento del stream; el último fragmento de OpenAI/Groq (solo uso) no trae texto.
    private static String textOf(org.springframework.ai.chat.model.ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return "";
        }
        String text = response.getResult().getOutput().getText();
        return text != null ? text : "";
    }

    // ===================== ASK (con memoria por conversación) =====================

    @Override
    public ChatResponse ask(ChatRequest request) {
        long started = System.nanoTime();

        // Conversación del usuario (o una nueva): la memoria es por conversación y persistida.
        Long conversationId = conversationMemory.resolveConversation(
                request.getConversationId(), request.getUserId(), request.getQuestion());
        request.setConversationId(conversationId);

        Guardrails.Verdict verdict = checkInput(request);
        if (!verdict.allowed()) {
            recordQuery(request, conversationId, QueryOutcome.BLOCKED, null, null, null, 0, started);
            ChatResponse blocked = new ChatResponse();
            blocked.setAnswer(verdict.message());
            blocked.setConversationId(conversationId);
            return blocked;
        }

        List<Document> docs =
                searchRelevantChunks(request.getQuestion(), request.getOrganizationId(), request.getAreaId());

        AISettingsRequest settings = resolveSettings(request.getOrganizationId(), request.getAreaId());
        String systemPrompt = resolveSystemPrompt(settings);
        String userPrompt = guardrails.userPrompt(buildContext(docs), request.getQuestion());

        // Historial reciente de la conversación (app.chat.memory.max-messages). Solo contiene
        // preguntas y respuestas "limpias": el CONTEXTO se manda únicamente en el turno actual
        // para que el prompt no crezca con los fragmentos de preguntas anteriores.
        List<Message> history = conversationMemory.history(conversationId);

        // Cadena de proveedores (el preferido de la organización primero) con fallback
        // automático al siguiente si uno falla (sin créditos, 429, 5xx, timeout...).
        LlmExecutor.Result<org.springframework.ai.chat.model.ChatResponse> result;
        try {
            result = llmExecutor.call(llmOptionsResolver.chainFor(settings), provider -> {
                    org.springframework.ai.chat.model.ChatResponse r = provider.chatClient().prompt()
                            .options(llmOptionsResolver.resolve(provider, settings))
                            .system(systemPrompt)
                            .messages(history)
                            .user(userPrompt)
                            .call()
                            .chatResponse();
                    String text = r != null && r.getResult() != null ? r.getResult().getOutput().getText() : null;
                    if (text == null || text.isBlank()) {
                        throw new EmptyLlmResponseException(provider.id());
                    }
                    return r;
                });
        } catch (RuntimeException e) {
            recordQuery(request, conversationId, QueryOutcome.ERROR, null, null, null, docs.size(), started);
            throw e;
        }
        LlmProvider provider = result.provider();
        org.springframework.ai.chat.model.ChatResponse llmResponse = result.value();
        String answer = llmResponse.getResult().getOutput().getText();
        String model = llmResponse.getMetadata() != null && llmResponse.getMetadata().getModel() != null
                && !llmResponse.getMetadata().getModel().isBlank()
                ? llmResponse.getMetadata().getModel()
                : llmOptionsResolver.resolve(provider, settings).getModel();
        Usage usage = usageOf(llmResponse);

        ChatResponse response = new ChatResponse();
        if (guardrails.leaksInternals(answer)) {
            // La respuesta filtra las instrucciones internas: se reemplaza y no se guarda.
            logLeak(conversationId, request);
            recordQuery(request, conversationId, QueryOutcome.MODERATED, provider.id(), model, usage,
                    docs.size(), started);
            response.setAnswer(Guardrails.REFUSAL);
            response.setConversationId(conversationId);
            response.setProvider(provider.id());
            return response;
        }

        // Moderación de la respuesta (ResponseModerator): si la rechaza se devuelve la negativa
        // y no se guarda nada en el historial.
        Guardrails.Verdict moderation = guardrails.checkAnswer(request.getQuestion(), answer);
        if (!moderation.allowed()) {
            logModerated(conversationId, request, moderation);
            recordQuery(request, conversationId, QueryOutcome.MODERATED, provider.id(), model, usage,
                    docs.size(), started);
            response.setAnswer(moderation.message());
            response.setConversationId(conversationId);
            response.setProvider(provider.id());
            return response;
        }

        // Solo se llega acá si algún proveedor respondió con texto: si fallan todos, la
        // pregunta no queda huérfana en el historial.
        conversationMemory.saveExchange(conversationId, request.getUserId(), request.getQuestion(), answer);
        recordQuery(request, conversationId, answeredOutcome(docs), provider.id(), model, usage, docs.size(), started);

        response.setAnswer(answer);
        response.setConversationId(conversationId);
        response.setProvider(provider.id());
        if (llmResponse != null && llmResponse.getMetadata() != null) {
            var metadata = llmResponse.getMetadata();
            response.setModel(metadata.getModel());
        }
        if (usage != null) {
            response.setUsage(new ChatResponse.Usage(usage.getPromptTokens(), usage.getCompletionTokens()));
        }
        return response;
    }

    // ===================== ASK STREAM (eventos SSE tipados) =====================

    /**
     * Pregunta con respuesta en streaming. Emite, en orden:
     * - meta: la conversación (nueva o existente), apenas abre el stream.
     * - delta: cada fragmento de texto que manda el modelo.
     * - replace (opcional): la moderación rechazó la respuesta ya enviada; trae la negativa que
     *   reemplaza todo el texto, y no se guarda en el historial.
     * - done: al terminar, después de guardar el intercambio en el historial; incluye el
     *   proveedor que respondió y el modelo.
     * - error (en lugar de done): si falla algo una vez abierto el stream. Nunca se corta el
     *   SSE "en silencio": el front siempre recibe done o error.
     *
     * Lo que falla ANTES de abrir el stream (conversación ajena, error de base al buscar
     * contexto) se lanza como excepción normal y el GlobalExceptionHandler responde el HTTP
     * correspondiente (404, 500...).
     */
    @Override
    public Flux<ChatStreamEvent> askStream(ChatRequest request) {
        long started = System.nanoTime();

        // Se resuelve antes de emitir: el controller devuelve el id en X-Conversation-Id.
        Long conversationId = conversationMemory.resolveConversation(
                request.getConversationId(), request.getUserId(), request.getQuestion());
        request.setConversationId(conversationId);
        Long userId = request.getUserId();
        String question = request.getQuestion();

        // Pregunta bloqueada por los guardrails: misma secuencia de eventos que una respuesta
        // normal (meta, delta, done) para que el front no necesite un caso aparte, pero sin
        // llamar al modelo ni guardar nada en el historial.
        Guardrails.Verdict verdict = checkInput(request);
        if (!verdict.allowed()) {
            recordQuery(request, conversationId, QueryOutcome.BLOCKED, null, null, null, 0, started);
            return Flux.just(ChatStreamEvent.meta(conversationId), ChatStreamEvent.delta(verdict.message()),
                    ChatStreamEvent.done(conversationId, null, null));
        }

        List<Document> docs =
                searchRelevantChunks(request.getQuestion(), request.getOrganizationId(), request.getAreaId());

        AISettingsRequest settings = resolveSettings(request.getOrganizationId(), request.getAreaId());
        String systemPrompt = resolveSystemPrompt(settings);
        String userPrompt = guardrails.userPrompt(buildContext(docs), request.getQuestion());

        List<Message> history = conversationMemory.history(conversationId);

        // Texto acumulado (para guardarlo al final) y proveedor que quedó respondiendo
        // (lo informa LlmExecutor con el primer fragmento; puede no ser el preferido si hubo
        // fallback). leaked: la respuesta empezó a filtrar las instrucciones internas.
        StringBuilder full = new StringBuilder();
        AtomicReference<LlmProvider> providerUsed = new AtomicReference<>();
        AtomicBoolean leaked = new AtomicBoolean(false);
        // Uso de tokens: OpenAI/Groq lo mandan en el último fragmento (stream-usage=true) y Claude
        // en el message_delta final; ese fragmento no trae texto y no llega al front.
        AtomicReference<Usage> usage = new AtomicReference<>();

        // Fallback al siguiente proveedor solo antes del primer fragmento (ver LlmExecutor).
        // Si un proveedor termina sin mandar nada se trata como falla (igual que en /ask), así
        // se prueba el siguiente en lugar de responder vacío.
        Flux<ChatStreamEvent> deltas = llmExecutor.stream(llmOptionsResolver.chainFor(settings),
                        provider -> provider.chatClient().prompt()
                                .options(llmOptionsResolver.resolve(provider, settings))
                                .system(systemPrompt)
                                .messages(history)
                                .user(userPrompt)
                                .stream()
                                .chatResponse()
                                .doOnNext(r -> {
                                    Usage reported = usageOf(r);
                                    if (reported != null) {
                                        usage.set(reported);
                                    }
                                })
                                .map(RagServiceImpl::textOf)
                                .filter(text -> !text.isEmpty())
                                .switchIfEmpty(Flux.error(new EmptyLlmResponseException(provider.id()))),
                        providerUsed::set)
                // Cada fragmento se revisa sobre la respuesta acumulada: si aparecen las
                // instrucciones internas se corta el stream y se manda la negativa.
                .handle((String chunk, SynchronousSink<String> sink) -> {
                    full.append(chunk);
                    if (guardrails.leaksInternals(full)) {
                        leaked.set(true);
                        logLeak(conversationId, request);
                        sink.next("\n\n" + Guardrails.REFUSAL);
                        sink.complete();
                    } else {
                        sink.next(chunk);
                    }
                })
                .map(ChatStreamEvent::delta);

        // Al completar el stream (no ante error ni si el cliente corta) se modera la respuesta
        // completa, se guarda el intercambio y recién después se emite "done": así, cuando el
        // front manda la pregunta siguiente, este turno ya está en el historial. Si la moderación
        // la rechaza, se emite "replace" con la negativa (el front reemplaza el texto mostrado)
        // y no se guarda. Va en boundedElastic porque la moderación y JPA bloquean y el stream
        // puede terminar en un hilo de Netty.
        Flux<ChatStreamEvent> persistAndDone = Mono.fromCallable(() -> {
                    List<ChatStreamEvent> events = new ArrayList<>(2);
                    String answer = full.toString();
                    LlmProvider provider = providerUsed.get();
                    String providerId = provider != null ? provider.id() : null;
                    String model = provider != null ? llmOptionsResolver.resolve(provider, settings).getModel() : null;
                    QueryOutcome outcome = leaked.get() ? QueryOutcome.MODERATED : answeredOutcome(docs);
                    if (!answer.isBlank() && !leaked.get()) {
                        Guardrails.Verdict moderation = guardrails.checkAnswer(question, answer);
                        if (!moderation.allowed()) {
                            logModerated(conversationId, request, moderation);
                            events.add(ChatStreamEvent.replace(moderation.message()));
                            outcome = QueryOutcome.MODERATED;
                        } else {
                            try {
                                conversationMemory.saveExchange(conversationId, userId, question, answer);
                            } catch (RuntimeException e) {
                                // El usuario ya vio la respuesta completa: se cierra con done
                                // igual y la falla queda en el log.
                                log.error("Could not save streamed answer for conversation {}: {}",
                                        conversationId, e.getMessage(), e);
                            }
                        }
                    }
                    recordQuery(request, conversationId, outcome, providerId, model, usage.get(), docs.size(), started);
                    events.add(ChatStreamEvent.done(conversationId, providerId, model));
                    return events;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapIterable(events -> events);

        // Cualquier error dentro del stream se convierte en un evento "error" y el stream se
        // cierra normalmente (sin onErrorResume el SSE se cortaba sin aviso para el front).
        // El registro del error va en boundedElastic (JPA bloquea; el error puede llegar en un
        // hilo de Netty). Si el cliente corta el stream no se registra nada.
        return Flux.concat(Mono.just(ChatStreamEvent.meta(conversationId)), deltas, persistAndDone)
                .onErrorResume(e -> Mono.fromRunnable(() -> recordQuery(request, conversationId, QueryOutcome.ERROR,
                                providerUsed.get() != null ? providerUsed.get().id() : null, null, usage.get(),
                                docs.size(), started))
                        .subscribeOn(Schedulers.boundedElastic())
                        .thenMany(Flux.just(toStreamError(e, conversationId, !full.isEmpty()))));
    }

    // Traduce la excepción a un evento "error" con un mensaje apto para el usuario; el detalle
    // técnico queda solo en el log (LlmExecutor ya loguea las fallas de cada proveedor).
    private ChatStreamEvent toStreamError(Throwable e, Long conversationId, boolean partial) {
        if (partial) {
            // Falló a mitad de la respuesta: ya no se puede cambiar de proveedor y lo recibido
            // no se guarda en el historial.
            return ChatStreamEvent.error(ChatStreamEvent.ERROR_STREAM_INTERRUPTED,
                    "The answer was interrupted. Try again.", true);
        }
        if (e instanceof LlmUnavailableException) {
            return ChatStreamEvent.error(ChatStreamEvent.ERROR_LLM_UNAVAILABLE, e.getMessage(), false);
        }
        log.error("Unexpected error in chat stream for conversation {}: {}", conversationId, e.getMessage(), e);
        return ChatStreamEvent.error(ChatStreamEvent.ERROR_INTERNAL, "Internal server error", false);
    }
}