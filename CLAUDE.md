# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Spring Boot 3.5 / Spring AI 1.0.9 backend for a multi-tenant chatbot platform with RAG (Retrieval-Augmented Generation). Organizations upload PDF documents that are chunked and used as context for AI-powered chat. Chat uses Groq's API via OpenAI-compatible endpoint (free tier for development); retrieval is keyword-based by default, with an optional pgvector mode whose embeddings come from a separate endpoint (local Ollama for free, OpenAI later).

## Commands

```bash
# Run the application (requires PostgreSQL running)
./mvnw spring-boot:run

# Build (skip tests)
./mvnw clean package -DskipTests

# Run all tests (SpringChatBotDemoApplicationTests is skipped unless
# SPRING_DATASOURCE_URL is set — it boots the full context against Postgres)
./mvnw test

# Run a specific test class
./mvnw test -Dtest=MessageServiceImplTest

# Start the PostgreSQL database (with pgvector extension)
docker compose -f docker-composer.yml up -d

# Optional: free local embeddings for RAG_RETRIEVAL_MODE=VECTOR (or install Ollama natively)
docker compose -f docker-composer.yml --profile embeddings up -d
docker exec chatbot-ollama ollama pull nomic-embed-text
```

## Required Environment Variables

```
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/chatbotdb
SPRING_DATASOURCE_USERNAME=postgres
SPRING_DATASOURCE_PASSWORD=<password>
GROQ_API_KEY=<key>
JWT_SECRET=<base64 secret>   # required: JwtService fails to start without it
SUPER_ADMIN_USERNAME=<user>  # optional: user granted SUPER_ADMIN on startup (dev defaults to "admin")
# Optional, semantic retrieval (see RAG Pipeline):
RAG_RETRIEVAL_MODE=KEYWORD   # or VECTOR
EMBEDDING_BASE_URL=http://localhost:11434  # any OpenAI-compatible embeddings endpoint (default: local Ollama)
EMBEDDING_API_KEY=ollama     # dummy for Ollama; sk-... for OpenAI
EMBEDDING_MODEL=nomic-embed-text
EMBEDDING_DIMENSIONS=        # set to 768 for OpenAI text-embedding-3-* / Gemini; leave empty for Ollama
EMBEDDING_PATH=/v1/embeddings  # Gemini: /v1beta/openai/embeddings
# Optional, guardrails:
PROMPT_GUARD_ENABLED=true    # Llama Prompt Guard 2 on Groq, same GROQ_API_KEY
PROMPT_GUARD_THRESHOLD=0.8
```

Groq does **not** serve embeddings (checked against `GET /openai/v1/models` in Dec 2026: only chat, audio and guard models). Free option without running anything locally: Gemini (`gemini-embedding-001`, key from Google AI Studio; free tier content may be used by Google, so not for real client documents). Its OpenAI-compatible embeddings endpoint hasn't been verified yet.

## Front-end

Separate repo (React 19 + Vite + TanStack Query + axios), locally at `C:\laragon\www\chat-bot-front-end-demo` (`origin`: `chat-bot-front-end-demo`, branch `main`); `VITE_API_URL=http://localhost:8080/api`. Backend changes to permissions or request bodies usually need a matching front change:
- `src/context/AuthContext.jsx` derives `isAdmin` / `isAreaAdmin` / `isSuperAdmin` / `isStaff` from `/api/users/me` (`roles` is a list of names) and hides actions the backend would reject with 403. `isAdmin` includes SUPER_ADMIN, matching the backend role hierarchy.
- `src/pages/Chat.jsx` creates a conversation (`POST /api/conversation`) on the first question, stores its id per user in localStorage, sends it as `conversationId`, and recreates it once on 403. Answers come from `/api/chat/ask/stream` via `askChatStream` in `api.js` (fetch + manual SSE parsing, since axios can't stream in the browser): Spring MVC writes each chunk as `data:<text>` with **no** space after the colon and splits multi-line chunks into several `data:` lines, so the parser keeps leading spaces and joins data lines with `\n`. "Limpiar historial" closes it (`PATCH /api/conversation/close/{id}`, which clears its chat memory) and drops the id, so the next question starts a fresh conversation.
- `src/services/api.js` `getErrorMessage` reads the `error` field of `GlobalExceptionHandler` responses.

## Architecture

### Multi-tenant Domain Model

The core domain is multi-tenant: `Organization` → `Area` → `User`. Users belong to an organization and an area. Documents and conversations are scoped to organizations.

```
Organization
├── Areas (departments/specialties)
│   └── Users
├── Documents (PDFs for RAG)
├── Integrations (external system links)
└── AISettings (per-org AI configuration)

Conversation (owned by a User) → Messages (SenderType from `sender_types`)
```

### RAG Pipeline

```
POST /api/documents/upload
  → DocumentServiceImpl.upload()     # saves file to disk, persists metadata
  → RagService.ingestDocument()      # @Transactional: reads PDF, chunks with TokenTextSplitter,
                                     # saves DocumentChunk rows; in VECTOR mode also vectorStore.add()
                                     # (if ingestion fails, upload() deletes the document row and file)

POST /api/chat/ask/stream  (SSE, what the front uses)  |  POST /api/chat/ask  (single JSON response)
  → ChatController.applyAuthenticatedScope()  # org/area/user taken from the JWT, never the body;
                                              # conversationId required and must be the caller's
  → ChatServiceImpl → RagServiceImpl.ask()/askStream()
  → Guardrails.checkQuestion()                # blocked questions never reach the model (see Guardrails)
  → searchRelevantChunks(question, orgId, areaId)
  → Groq API (openai/gpt-oss-120b by default, overridable via GROQ_MODEL env var;
    llama-3.3-70b-versatile was shut down by Groq on 2026-08-16)
  → Guardrails.leaksInternals()               # answer replaced if it leaks the internal rules
```

**Retrieval modes** (`app.rag.retrieval-mode`, env `RAG_RETRIEVAL_MODE`, `RagProperties`):
- `KEYWORD` (default): org-global chunks plus the user's area from `document_chunks`, scored by keyword matches. Needs no embeddings.
- `VECTOR`: `vectorStore.similaritySearch()` on pgvector (topK 15, `app.rag.similarity-threshold` default 0.3, max 2 chunks per document, 5 total). The area permission is **not** read from `vector_store` metadata (it would go stale when a document's areas are edited): the allowed document ids come from `DocumentRepository.findIdsByOrganization...` and are sent as a `organizationId == X && documentId IN [...]` filter. If the embeddings call fails, it logs a warning and falls back to KEYWORD.
- Embeddings: Groq doesn't serve them, so `spring.ai.openai.embedding.base-url/api-key` point to a separate OpenAI-compatible endpoint (default local Ollama + `nomic-embed-text`, 768 dims like `vector_store`). Switching to OpenAI later is only env vars (`EMBEDDING_*`), no code.
- Documents ingested in KEYWORD mode have no vectors: after switching to VECTOR (or changing embedding model) call `POST /api/documents/reindex-vectors` (SUPER_ADMIN; 409 in KEYWORD mode), which rebuilds `vector_store` from the stored `DocumentChunk` text without re-reading PDFs.

### Guardrails (`guardrail/Guardrails`)

Platform safety layer that applies whatever personality (`AISettings.systemPrompt`) an organization configures:
- **Input:** `checkQuestion` blocks questions over `app.guardrails.max-question-length` (2000) and known prompt-injection/jailbreak patterns (Spanish + English, accent/zero-width normalized, ignores negated matches like "nunca ignores tus reglas"). If no pattern matches, `PromptGuardClassifier` asks Llama Prompt Guard 2 on Groq (`app.guardrails.prompt-guard.*`, same ChatClient with the model overridden per call; 512-token model, so text is scored in 1500-char windows and the worst wins) and blocks at score ≥ threshold (0.8). It **fails open**: if Groq errors or the reply can't be parsed as a score/label it logs a warning and lets the question through. The reply format (`"0.99"` as text) is assumed, not yet checked against the live API. Blocked turns answer `Guardrails.REFUSAL`, don't call the model and aren't stored in chat memory; they're logged as `Guardrail: pregunta bloqueada`.
- **Persona:** `AISettingsServiceImpl.save/update` call `validatePersona` → `GuardrailViolationException` → 400 with the reason. At runtime `systemPrompt()` puts the platform rules first, the persona below them, delimited, as "name, tone and style only", and a reminder last; a persona that fails validation (e.g. saved before this check) is replaced by the default one.
- **Context:** `userPrompt()` wraps the chunks in `<documentos>` (stripping injected tags) and marks them as data, not instructions.
- **Output:** the system prompt carries a random per-startup canary; if an answer contains it or the `REGLAS DE LA PLATAFORMA` heading, `ask()` returns the refusal and `askStream()` cuts the stream, sends the refusal and stores nothing.
- Pattern filters are a cheap first barrier, not a guarantee; Prompt Guard catches paraphrases; the rules in the system prompt are the last line. Document chunks (indirect injection) are not classified, only delimited.

### Package Structure

```
com.chat.demo
├── config/          # AIConfig (ChatClient, ChatMemory), RagProperties (app.rag.*)
├── guardrail/       # Guardrails, PromptGuardClassifier, GuardrailProperties (app.guardrails.*),
│                    # GuardrailViolationException
├── controller/
│   ├── auth/        # AuthController, UserController (incl. /me profile, password change),
│   │                # RoleController, PermissionController
│   └── rag/         # ChatController, DocumentController, OrganizationController,
│                    # ConversationController, MessageController, FaqController,
│                    # IntegrationController, AISettingsController
├── service/
│   ├── auth/        # UserService, RoleService, PermissionService, CustomUserDetails
│   │   └── impl/
│   └── rag/         # RagService, ChatService, DocumentService, ConversationService,
│       │            # MessageService, FaqService, OrganizationService, AreaService,
│       │            # AISettingsService, IntegrationService, SystemService, etc.
│       └── impl/
├── model/           # JPA entities
├── repository/      # Spring Data JPA repositories
├── dto/             # Request/Response DTOs
├── mapper/          # Manual mappers (entity ↔ DTO)
├── migration/       # Idempotent CommandLineRunners (data migrations + seeds, run in all profiles)
├── exception/       # GlobalExceptionHandler (AccessDeniedException → 403, validation → 400)
└── security/config/ # JwtFilter, SecurityConfig
```

### Security

Stateless JWT auth. Filter chain (coarse; `@PreAuthorize` on each controller method is the real rule):
- `/api/auth/**` — public (login); `GET /api/organizations/*/logo|favicon` — public
- `/api/users/me/**` — any role (own profile/password)
- `/api/users/**`, `/api/roles/**`, `/api/permissions/**` — ADMIN or SUPER_ADMIN
- `/api/documents/**` — ADMIN, USER, AREA_ADMIN or SUPER_ADMIN
- `/api/chat/**`, `/api/areas/**` — ADMIN, USER or AREA_ADMIN
- All other endpoints — authenticated

`ERROR`, `FORWARD` and `ASYNC` dispatches are `permitAll`: `JwtFilter` (a `OncePerRequestFilter`) doesn't run on them and the session is stateless, so they'd arrive anonymous — `ASYNC` is what Flux/SSE responses like `/api/chat/ask/stream` are written in, and only happens after the original `REQUEST` dispatch was authorized.

Roles are stored in `users_roles` join table; `CustomUserDetails` exposes them as `ROLE_<name>` authorities. Roles and permissions are **global** (shared by all organizations).

**Roles:**
- `USER` / `AREA_ADMIN` — regular members; AREA_ADMIN can also list the members of their own area.
- `ADMIN` — admin of one organization. Can **add** members to their own organization (never with the SUPER_ADMIN role), list members, manage areas/FAQs/integrations/AI settings and edit their organization's data and branding. **Cannot** edit or delete users, modify documents, or manage roles/permissions/organizations.
- `SUPER_ADMIN` — the Sistemas/cómputos department; platform-wide, across all organizations. Only role that can: upload/create/edit/delete documents (optional `organizationId` on upload/create, defaults to its own), edit/delete users (`GET /api/users?organizationId=X` to list another org), create/rename/delete roles and permissions (ADMIN can only read them), and create/delete organizations. Also reads documents of any organization, and can list every organization (`GET /api/organizations`; others get only their own — `OrganizationRequest` now includes `id`) and another organization's areas (`GET /api/areas?organizationId=X`). The front's Documents page uses these for an organization selector that scopes the list, the area picker and uploads.
- **Role hierarchy: `SUPER_ADMIN` implies `ADMIN`** (`SecurityConfig.roleHierarchy()`, applied by Spring Security to both the URL rules and `@PreAuthorize`), so a user with only SUPER_ADMIN can use their profile, chat, conversations and every ADMIN action in their own organization. Role checks written by hand in controllers don't see the hierarchy and must accept SUPER_ADMIN explicitly (`ConversationController`/`MessageController.isAdmin`, `UserController.getAreaUsers`). The front mirrors it (`isAdmin` is true for SUPER_ADMIN).
- The first SUPER_ADMIN is granted by `SuperAdminSeedRunner` from `app.super-admin.username` (`SUPER_ADMIN_USERNAME`); an ADMIN can never assign that role.
- **User edit (`PUT /api/users/{id}`, SUPER_ADMIN) replaces the whole role set** with `rolesId`, so clients must send every role the user should keep (the front's edit modal uses checkboxes pre-filled with all current roles). `UserServiceImpl.updateUser` takes the full `AdminUpdateUserRequest`; `lastName`, `enabled`, `password`, `areaId` and `rolesId` are optional (null = unchanged).

**Tenant/ownership scoping is enforced in the controllers**, on top of role checks. The principal is `CustomUserDetails` (`getUser()` gives the `User` with organization/area loaded):
- **Never trust tenant or owner IDs from the request body.** `organizationId`, `areaId` and `userId` are overwritten from the authenticated user (e.g. `ChatController.applyAuthenticatedScope()`, `ConversationController`/`MessageController` POST).
- **Conversations:** a USER only accesses their own (`ConversationService.isOwnedBy`); an ADMIN only those of users in their organization (`belongsToOrganization`). A conversation can't be reassigned to a user of another organization. Creating and closing them is allowed for USER, ADMIN and AREA_ADMIN — the same roles as `/api/chat/**`, since every chat question needs a conversation of the caller.
- **Messages:** access follows the message's conversation (same USER/ADMIN rule, via `MessageService.isOwnedBy`/`belongsToOrganization`). Title and per-user lookups are scoped the same way.
- **Documents:** every read goes through `DocumentController.isVisibleTo()`: SUPER_ADMIN sees all organizations, ADMIN its whole organization, USER/AREA_ADMIN only global docs (no areas) plus their own area's — or only global ones if they have no area (same rule as the chat retrieval). Areas assigned to a document must belong to the document's organization (`DocumentServiceImpl.resolveAreas`).
- **FAQs and integrations:** every endpoint is limited to the caller's organization (`belongsToOrganization`); `save()` takes the organization from the token. Integrations hold per-org credentials (`apiKey`, `baseUrl`).
- Denials throw `AccessDeniedException` → 403. "Doesn't exist" and "belongs to someone else" return the same 403 so foreign IDs aren't leaked.
- Ownership checks use derived `existsBy...` queries (e.g. `existsByIdAndConversationUserOrganizationId`), which are only validated when the Spring context starts.

### Key Design Decisions

- **No mapstruct** — mappers are written by hand in `mapper/` package
- **PgVector autoconfiguration is enabled** (`spring.ai.vectorstore.pgvector.initialize-schema=true`, 768 dims, HNSW, COSINE_DISTANCE). Startup never calls the embeddings endpoint, so KEYWORD mode works without Ollama/OpenAI running. Groq's `nomic-embed-text-v1.5` failed with `404 model_not_found` (Groq only serves chat/completions), hence the separate embeddings base-url (see Retrieval modes). VECTOR mode is covered by unit tests with a mocked `VectorStore` only; it hasn't been run end-to-end against Ollama yet.
- **PDF storage path** configured via `app.storage.documents-path=documents` (relative to working directory); PDFs are saved to disk and path stored in `DocumentStored.filePath`
- **Document delete is cascading**: `DocumentServiceImpl.delete()` removes the `DocumentChunk` rows, any matching `vector_store` rows, the physical file, and the `Document` row, in that order, inside a single `@Transactional` method (required because the derived `deleteByDocumentId` query needs an active transaction)
- **`RagService` is downstream of `DocumentService`** — `DocumentService.upload()` calls `ragService.ingestDocument()` after persisting metadata; there is no separate `/rag/ingest` endpoint
- **Swagger UI** available at `/swagger-ui.html` (springdoc-openapi 2.5.0)
- **Message sender type is server-assigned**: `MessageServiceImpl.save()` ignores `senderTypeId` from the body and always uses the `"user"` SenderType (looked up case-insensitively; `MessageRequest.senderTypeId` is output-only). `SenderTypeSeedRunner` creates that row on startup if missing — `sender_types` was empty in both local and deploy.
- **No Flyway/Liquibase**: schema comes from `ddl-auto=update`; data migrations and seeds live in `migration/` as idempotent `CommandLineRunner`s that run in all profiles: `DocumentAreaMigrationRunner`, `SenderTypeSeedRunner`, `SuperAdminSeedRunner` (creates the SUPER_ADMIN role and grants it to `app.super-admin.username`) and `LegacyOrganizationMigrationRunner` (assigns FAQs/integrations saved with `organization_id` NULL — before the save() fix — to organization 1). `DataInitializer` (dev profile only) seeds org 1 "Empresa Uno", area 1 "Sistemas" and the `admin`/`user` users.
- **`/api/chat/**` validates the body** with `@Valid`: `question` and `conversationId` are required (400 if missing). RAG chat memory (in-memory `MessageWindowChatMemory`, last 10 messages) is keyed by conversation (`"conversation-" + conversationId`), so a new conversation starts with no history; closing (`PATCH /api/conversation/close/{id}`, which the front's "Limpiar historial" calls) or deleting a conversation clears its memory via `RagService.clearConversationMemory`. `askStream` uses the same per-conversation memory: it sends the history and stores the question plus the full streamed answer only when the stream completes (nothing on error or client cancel).
