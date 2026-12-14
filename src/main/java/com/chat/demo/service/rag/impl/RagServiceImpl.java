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
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.core.io.FileSystemResource;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chat.demo.config.RagProperties;
import com.chat.demo.dto.AISettingsRequest;
import com.chat.demo.dto.ChatRequest;
import com.chat.demo.dto.ChatResponse;
import com.chat.demo.guardrail.Guardrails;
import com.chat.demo.model.Area;
import com.chat.demo.model.DocumentChunk;
import com.chat.demo.model.DocumentStored;
import com.chat.demo.repository.DocumentChunkRepository;
import com.chat.demo.repository.DocumentRepository;
import com.chat.demo.service.rag.AISettingsService;
import com.chat.demo.service.rag.RagService;

import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SynchronousSink;

@Service
@RequiredArgsConstructor
public class RagServiceImpl implements RagService {

    private static final Logger log = LoggerFactory.getLogger(RagServiceImpl.class);

    // --- Campos inyectados por constructor (RequiredArgsConstructor) ---
    private final VectorStore vectorStore;
    private final ChatClient chatClient;
    private final DocumentRepository documentRepository;
    private final DocumentChunkRepository chunkRepository;
    private final AISettingsService aiSettingsService;
    private final ChatMemory chatMemory;
    private final Guardrails guardrails;
    private final RagProperties ragProperties;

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
                .orElseThrow(() -> new RuntimeException("Document not found"));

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
                    .embeddingId(embeddingId(documentId, i))
                    .build());
        }
        chunkRepository.saveAll(chunks);

        if (ragProperties.vectorEnabled()) {
            vectorStore.add(toVectorDocuments(document, chunks));
            log.info("Document id={} embedded: {} chunks", documentId, chunks.size());
        }
    }

    @Override
    public int reindexVectors() {
        if (!ragProperties.vectorEnabled()) {
            throw new IllegalStateException("El retrieval vectorial está desactivado (app.rag.retrieval-mode=KEYWORD)");
        }
        int total = 0;
        for (DocumentStored document : documentRepository.findAll()) {
            List<DocumentChunk> chunks = chunkRepository.findByDocumentIdOrderByChunkIndexAsc(document.getId());
            vectorStore.delete(new FilterExpressionBuilder().eq("documentId", document.getId()).build());
            if (!chunks.isEmpty()) {
                vectorStore.add(toVectorDocuments(document, chunks));
                total += chunks.size();
            }
        }
        log.info("vector_store reindexado: {} chunks", total);
        return total;
    }

    private static String embeddingId(Long documentId, int index) {
        return "doc_" + documentId + "_chunk_" + index;
    }

    // Los metadatos identifican el chunk. El permiso por área NO se toma de acá (podría quedar
    // desactualizado si se editan las áreas del documento): searchRelevantChunks filtra por los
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
                log.warn("Búsqueda vectorial falló ({}), se usa retrieval por palabras clave", e.getMessage());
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
        if (candidates == null) {
            return List.of();
        }
        // Ya vienen ordenados por similitud: se limita a MAX_CHUNKS_PER_DOCUMENT por documento
        // para que un solo PDF no ocupe todo el contexto.
        Map<String, Integer> perDocument = new HashMap<>();
        List<Document> selected = new ArrayList<>();
        for (Document doc : candidates) {
            String documentKey = String.valueOf(doc.getMetadata().get("documentId"));
            int count = perDocument.merge(documentKey, 1, Integer::sum);
            if (count <= MAX_CHUNKS_PER_DOCUMENT) {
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

    private String resolveOrgPersona(Long organizationId, Long areaId) {
        try {
            AISettingsRequest settings = aiSettingsService.getActiveSettings(organizationId, areaId);
            return settings.getSystemPrompt();
        } catch (RuntimeException e) {
            log.debug("No hay AISettings activo para organizationId={}, areaId={}, se usa la personalidad por defecto",
                    organizationId, areaId);
            return null;
        }
    }

    // ===================== ASK (con ChatMemory) =====================

    // La memoria del chat es por conversación (no por usuario): empezar una conversación
    // nueva ("Limpiar historial" en el front) arranca sin historial previo. El
    // conversationId ya fue validado como propio del usuario en ChatController.
    private static String memoryKey(Long conversationId) {
        return "conversation-" + conversationId;
    }

    @Override
    public void clearConversationMemory(Long conversationId) {
        chatMemory.clear(memoryKey(conversationId));
    }

    // Todo lo que necesita una llamada al modelo. Las reglas de la plataforma (Guardrails)
    // envuelven siempre a la personalidad de la organización.
    private record PreparedPrompt(String systemPrompt, String userPrompt, List<Message> history, String memoryKey) {
    }

    private PreparedPrompt prepare(ChatRequest request) {
        List<Document> docs =
                searchRelevantChunks(request.getQuestion(), request.getOrganizationId(), request.getAreaId());
        String systemPrompt = guardrails.systemPrompt(
                resolveOrgPersona(request.getOrganizationId(), request.getAreaId()));
        String userPrompt = guardrails.userPrompt(buildContext(docs), request.getQuestion());
        // Historial reciente (últimos 10 mensajes). Solo contiene preguntas y respuestas
        // "limpias": el CONTEXTO se manda únicamente en el turno actual para que el prompt
        // no crezca con los fragmentos de preguntas anteriores (límite de tokens de Groq).
        String key = memoryKey(request.getConversationId());
        return new PreparedPrompt(systemPrompt, userPrompt, chatMemory.get(key), key);
    }

    // Una pregunta bloqueada no llega al modelo ni se guarda en la memoria, para que el
    // intento no quede en el historial de los turnos siguientes.
    private Guardrails.Verdict checkInput(ChatRequest request) {
        Guardrails.Verdict verdict = guardrails.checkQuestion(request.getQuestion());
        if (!verdict.allowed()) {
            log.warn("Guardrail: pregunta bloqueada ({}) organizationId={} userId={} conversationId={}",
                    verdict.reason(), request.getOrganizationId(), request.getUserId(), request.getConversationId());
        }
        return verdict;
    }

    private void logLeak(ChatRequest request) {
        log.warn("Guardrail: respuesta con instrucciones internas reemplazada organizationId={} userId={} conversationId={}",
                request.getOrganizationId(), request.getUserId(), request.getConversationId());
    }

    @Override
    public ChatResponse ask(ChatRequest request) {
        ChatResponse response = new ChatResponse();

        Guardrails.Verdict verdict = checkInput(request);
        if (!verdict.allowed()) {
            response.setAnswer(verdict.message());
            return response;
        }

        PreparedPrompt prompt = prepare(request);

        String answer = chatClient.prompt()
                .system(prompt.systemPrompt())
                .messages(prompt.history())
                .user(prompt.userPrompt())
                .call()
                .content();

        if (guardrails.leaksInternals(answer)) {
            logLeak(request);
            response.setAnswer(Guardrails.REFUSAL);
            return response;
        }

        // Se guarda en memoria solo si el modelo respondió, para no dejar preguntas
        // huérfanas en el historial cuando la llamada falla.
        chatMemory.add(prompt.memoryKey(), new UserMessage(request.getQuestion()));
        if (answer != null && !answer.isBlank()) {
            chatMemory.add(prompt.memoryKey(), new AssistantMessage(answer));
        }

        response.setAnswer(answer);
        return response;
    }

    // ===================== ASK STREAM =====================

    @Override
    public Flux<String> askStream(ChatRequest request) {

        Guardrails.Verdict verdict = checkInput(request);
        if (!verdict.allowed()) {
            return Flux.just(verdict.message());
        }

        PreparedPrompt prompt = prepare(request);

        // Flux.defer: un acumulador por suscripción. La pregunta y la respuesta completa se
        // guardan solo si el stream termina bien; si falla o el cliente cancela no se guarda
        // nada, igual que ask() no deja preguntas huérfanas cuando la llamada falla.
        // Cada fragmento se revisa sobre la respuesta acumulada: si aparecen las instrucciones
        // internas, se corta el stream, se manda la negativa y no se guarda el turno.
        return Flux.defer(() -> {
            StringBuilder answer = new StringBuilder();
            AtomicBoolean leaked = new AtomicBoolean(false);
            return chatClient.prompt()
                    .system(prompt.systemPrompt())
                    .messages(prompt.history())
                    .user(prompt.userPrompt())
                    .stream()
                    .content()
                    .handle((String chunk, SynchronousSink<String> sink) -> {
                        answer.append(chunk);
                        if (guardrails.leaksInternals(answer)) {
                            leaked.set(true);
                            sink.next("\n\n" + Guardrails.REFUSAL);
                            sink.complete();
                        } else {
                            sink.next(chunk);
                        }
                    })
                    .doOnComplete(() -> {
                        if (leaked.get()) {
                            logLeak(request);
                            return;
                        }
                        chatMemory.add(prompt.memoryKey(), new UserMessage(request.getQuestion()));
                        if (!answer.toString().isBlank()) {
                            chatMemory.add(prompt.memoryKey(), new AssistantMessage(answer.toString()));
                        }
                    });
        });
    }
}
