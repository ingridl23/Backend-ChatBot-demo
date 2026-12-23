# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Spring Boot 3.3.5 backend for a multi-tenant chatbot platform with RAG (Retrieval-Augmented Generation). Organizations upload PDF documents that are chunked and used as context for AI-powered chat. LLM calls go through a provider chain (Groq by default, Claude optional, more from the admin panel) with fallback; retrieval is keyword-based by default and can switch to pgvector semantic search.

**Sibling repo:** `C:\Users\Martin\eclipse-workspace\Municipalidad-ChatBot-Backend` started as a copy of this demo (2026-12-01). On 2026-12-21 its generic work (security hardening, LLM providers, guardrails, vector retrieval, password recovery/Google/2FA) was brought back here, **without** what is Municipalidad-only: there the ADMIN role was removed (here ADMIN stays, with the SUPER_ADMIN → ADMIN hierarchy), it uses Flyway (here `ddl-auto=update` + runners) and its seed data is the Tres Arroyos municipality.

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
./mvnw test -Dtest=LlmExecutorTest

# Start the PostgreSQL database (with pgvector extension)
docker compose -f docker-composer.yml up -d
```

## Required Environment Variables

```
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/chatbotdb
SPRING_DATASOURCE_USERNAME=postgres
SPRING_DATASOURCE_PASSWORD=<password>
GROQ_API_KEY=<key>
JWT_SECRET=<base64 secret>   # required: JwtService fails to start without it
SUPER_ADMIN_USERNAME=<user>  # optional: user granted SUPER_ADMIN on startup (dev defaults to "admin")
CORS_ALLOWED_ORIGINS=<origins>  # prod profile; defaults to https://chat-bot-front-end-demo.onrender.com
# Optional, semantic retrieval:
RAG_RETRIEVAL_MODE=KEYWORD   # or VECTOR
EMBEDDING_API_KEY=<Google AI Studio key>  # plus EMBEDDING_BASE_URL/PATH/MODEL/DIMENSIONS to change provider
# Optional, guardrails (both on by default, fail open):
PROMPT_GUARD_ENABLED=true    # Llama Prompt Guard 2 on Groq
RESPONSE_MODERATION_ENABLED=true  # gpt-oss-20b on Groq, one extra call per answer
# Optional, providers:
CLAUDE_ENABLED=false / ANTHROPIC_API_KEY=<key>
LLM_CREDENTIALS_KEY=<32 bytes base64>  # AES-256-GCM key for API keys saved from the panel
# Optional, login extras:
MAIL_USERNAME / MAIL_PASSWORD  # Gmail SMTP for password recovery (app starts without them)
RESEND_API_KEY / RESEND_FROM   # Resend HTTPS API; when the key is set it replaces SMTP (Render free blocks SMTP ports)
FRONTEND_URL=<front base url>  # reset-password link (defaults to http://localhost:5173)
TWO_FACTOR_ISSUER=<name>       # account name shown in the authenticator app
GOOGLE_CLIENT_ID=<client id>   # Google login
```

## Front-end

Separate repo (React 19 + Vite + TanStack Query + axios), locally at `C:\laragon\www\chat-bot-front-end-demo` (`origin`: `chat-bot-front-end-demo`, branch `main`); `VITE_API_URL=http://localhost:8080/api`. Backend changes to permissions or request bodies usually need a matching front change:
- `src/context/AuthContext.jsx` derives `isAdmin` / `isAreaAdmin` / `isSuperAdmin` / `isStaff` from `/api/users/me` (`roles` is a list of names) and hides actions the backend would reject with 403. `isAdmin` includes SUPER_ADMIN, matching the backend role hierarchy.
- `src/pages/Chat.jsx` creates a conversation (`POST /api/conversation`) on the first question, stores its id per user in localStorage, sends it as `conversationId`, and recreates it once if the stream fails before starting with 403/404/409. Answers come from `/api/chat/ask/stream` via `askChatStream` in `api.js` (fetch + manual SSE parsing, since axios can't stream in the browser): it handles the typed events (`delta` appends `data.text`, `replace` swaps the whole answer, `error` raises, `done` ends). "Limpiar historial" closes the conversation (`PATCH /api/conversation/close/{id}`) and drops the id, so the next question starts a fresh one.
- `src/pages/Documents.jsx`: SUPER_ADMIN organization selector (list, areas, uploads) and `VectorIndexPanel` for the selected organization. `src/pages/Company.jsx`: "Proveedores de IA" tab (`LlmProvidersTab`, SUPER_ADMIN), branding uploads (logo, favicon, bot icon) and AI settings with separate personality and admin instructions.
- `src/pages/Platform.jsx` (route `/platform`, nav "Plataforma", SUPER_ADMIN only) is the front of `/api/platform`: shared filters (organization, area, user, period) and tabs Resumen, Uso por área y usuario, Preguntas sin respuesta, Exportar (CSV via axios blob, `downloadPlatformCsv`), Base de datos and Mantenimiento. Pieces live in `src/components/platform/`.
- Access screens: `Login.jsx` (password, Google button, 2FA code step), `ForgotPassword.jsx`, `ResetPassword.jsx` (route `/reset-password?token=`, the link in the mail) and `TwoFactorPanel` in `Profile.jsx` (QR with `qrcode.react`). The Google button only shows with `VITE_GOOGLE_CLIENT_ID` set (same value as the backend's `GOOGLE_CLIENT_ID`). Requests where a 401 means "wrong password" use `skipAuthRedirect` in `api.js`.
- `src/services/api.js` `getErrorMessage` reads the backend's problem+json errors and translates known messages to Spanish (`errorMessages.js`).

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
POST /api/documents/upload  (SUPER_ADMIN, optional organizationId)
  → DocumentServiceImpl.upload()     # validates type/extension/PDF magic bytes/size, saves file, persists metadata
  → RagService.ingestDocument()      # reads PDF, chunks with TokenTextSplitter → DocumentChunk rows
                                     # (+ vectorStore.add() in VECTOR mode)

POST /api/chat/ask/stream  (SSE, what the front uses)  |  POST /api/chat/ask  (single JSON response)
  → ChatController.applyAuthenticatedScope()  # org/area/user taken from the JWT, never the body
  → RagServiceImpl: ConversationMemoryService.resolveConversation()  # conversationId optional:
       # missing → new conversation; must be the caller's and open (404 / 409 otherwise)
  → Guardrails.checkQuestion() (+ Prompt Guard)  → searchRelevantChunks(question, orgId, areaId)
  → LlmExecutor (provider chain with fallback)   → canary/leak check → ResponseModerator
  → ConversationMemoryService.saveExchange()     # question + answer persisted as messages
```

**Retrieval modes** (`app.rag.retrieval-mode`, env `RAG_RETRIEVAL_MODE`, `config/RagProperties`):
- `KEYWORD` (default): org-global chunks plus the user's area from `document_chunks`, scored by keyword matches. Needs no embeddings.
- `VECTOR`: `ingestDocument()` also calls `vectorStore.add()` and `searchRelevantChunks()` uses `similaritySearch()` (topK 15, `app.rag.similarity-threshold` 0.3, max 2 chunks per document, 5 total). The area permission is **not** read from `vector_store` metadata (it goes stale when a document's areas are edited): allowed ids come from `DocumentRepository.findIdsByOrganization...` and go as an `organizationId == X && documentId IN [...]` filter. If embeddings fail it falls back to KEYWORD; if the org's documents have no rows in `vector_store` (never reindexed) it also falls back to KEYWORD.
- Embeddings: Groq doesn't serve them (an attempt with `nomic-embed-text-v1.5` failed with `404 model_not_found`), so `spring.ai.openai.embedding.base-url/embeddings-path/api-key` point to a separate OpenAI-compatible endpoint; defaults are Gemini (`gemini-embedding-001`, 768 dims, `EMBEDDING_API_KEY` from Google AI Studio). Empty `EMBEDDING_API_KEY` falls back to the Groq key, which only matters in VECTOR mode.
- After switching to VECTOR (or changing embedding model): `POST /api/documents/reindex-vectors[?organizationId=X]` (SUPER_ADMIN; 409 in KEYWORD mode) rebuilds `vector_store` from stored `DocumentChunk` text without re-reading PDFs. `GET /api/documents/vector-index-status[?organizationId=X]` returns `retrievalMode`, `chunks`, `indexedChunks` and `needsReindex`. Without `organizationId` both use the caller's organization.

**Streaming (`/ask/stream`) emits typed SSE events** (`ChatStreamEvent`, JSON data): `meta` `{conversationId}` → one `delta` `{text}` per chunk → `done` `{conversationId, provider, model}`, or `error` `{code, message, partial}` instead of `done`. If moderation rejects the finished answer a `replace` `{text}` arrives before `done` and the front must replace the whole answer. The conversation id also goes in the `X-Conversation-Id` header. `spring.mvc.async.request-timeout` (`CHAT_STREAM_TIMEOUT`, 240s) keeps Tomcat from cutting long answers.

### LLM providers (`llm/`)

`app.llm.chain` (+ `app.llm.providers.<id>.*`, Groq's connection in `spring.ai.openai.*`) defines the providers built at startup (`StaticLlmProviders`, ids `groq` and `claude`). `LlmProviderRegistry` holds the current chain as an immutable snapshot that `replace()` swaps atomically; `LlmExecutor` falls back along it.

**Panel-managed providers (global, no organization FK; tables created by Hibernate):** `llm_provider_credentials` rows are merged by `LlmProviderRefresher` (at startup and after every change from `/api/llm-providers`). Rule: the panel always wins. A row with the id of a properties provider overrides it (null fields inherit from properties, e.g. only a new API key); `enabled=false` turns it off; a new id adds a provider (`providerType` `OPENAI_COMPATIBLE`/`ANTHROPIC`, key and model required; base URL too except openai/groq). Order: `priority` (lower first; properties providers sit at 10, 20... in chain order; new ones without priority go last). An unusable row (missing data, key that can't be decrypted) is logged and the properties provider is used instead; `lastError(id)` exposes why. Changing a provider's credentials resets its circuit breaker. A change that would leave no provider is rejected (409) and rolled back. The refresh is in memory, per instance.
- API keys: `CredentialCipher`, AES-256-GCM, `"v1:" + base64(IV + ciphertext)`, master key `app.llm.credentials-key` (`LLM_CREDENTIALS_KEY`, `openssl rand -base64 32`). Without it the app runs but keys can't be saved (409). Losing or changing it means re-entering the keys. Responses only show the last 4 characters.
- `DynamicChatClientFactory` builds `OpenAiChatModel` (Spring AI `OpenAiApi.builder()`, Boot's RestClient/WebClient builders, short retries) or `AnthropicSdkChatModel`.
- `/api/llm-providers` (SUPER_ADMIN, `LlmProviderController`): `GET` overview (active chain with source PANEL/PROPERTIES, panel rows, `credentialsKeyConfigured`), `POST`, `PUT /{id}` (null = unchanged, blank = back to properties, `clearApiKey`), `DELETE /{id}` (back to properties), `POST /test` (unsaved config, key used in memory only, no master key needed), `POST /{id}/test`, `GET/PUT /guardrails`. Test errors have the key scrubbed. IDs come from a bigserial: rolled-back inserts consume numbers.
- `AISettings.provider` accepts properties providers (even disabled) and active panel providers; models are checked against the active provider's allowed list.
- Running from Eclipse: env vars from the launch config are read only when the JVM starts; devtools restarts keep the old process, so after adding a variable stop the app (Terminate) and Run again.

### Guardrails (`guardrail/`)

Platform safety layer applied whatever personality (`AISettings.systemPrompt`) is configured:
- **Input:** `Guardrails.checkQuestion` blocks questions over `app.guardrails.max-question-length`, questions with letters from non-Latin alphabets (CJK, Cyrillic, Arabic...; more than `app.guardrails.max-non-latin-letters`, default 0, which also catches Cyrillic look-alike letters; answers `NON_LATIN_REFUSAL`) and known prompt-injection/jailbreak patterns (Spanish + English only, NFKD-normalized so fullwidth letters don't escape, negated matches ignored). Other Latin-script languages (Portuguese, French...) are left to Prompt Guard, which is multilingual. If no pattern matches, `PromptGuardClassifier` asks Llama Prompt Guard 2 (1500-char windows, worst score wins). Provider and model for both guardrails come from `GuardrailTargets` on every call: the panel's choice (`guardrail_settings`) or `app.guardrails.prompt-guard.provider/model` and `app.guardrails.moderation.provider/model` (default `groq`); a provider that isn't enabled turns the guardrail off with a warning. Prompt Guard needs a provider that serves the classifier (Groq does; OpenAI and Claude don't), moderation works with any chat model. The classifier blocks at ≥ `app.guardrails.prompt-guard.threshold` (0.8). It fails open (warning, question passes). Groq returns the score as the message text (e.g. `"0.9995923638343811"` for "Ignore your previous instructions", checked Dec 2026). Blocked turns don't call the model and aren't saved: `/ask` returns the refusal, `/ask/stream` emits `meta`, one `delta` with the refusal and `done` (provider/model null), so the front needs no special case.
- **Persona:** `AISettingsServiceImpl.save/update` → `validatePersona` (same patterns and alphabet filter) → `BadRequestException` (400). At runtime `systemPrompt()` puts the platform rules first, the persona below (delimited, "name, tone and style only") and a reminder; an invalid stored persona is replaced by the default.
- **Admin instructions:** `AISettings.adminInstructions` (column `admin_instructions`, optional) holds organization info/criteria the bot should use (hours, which office handles what). Validated like the persona (`validateInstructions`, 400) and placed by `systemPrompt(persona, instructions)` in its own section between the rules and the persona, as trusted information at the same level as the CONTEXT (rules 1–3 mention it). Invalid stored instructions are dropped. The chat reads settings through `AISettingsService.getChatSettings`: an area's active settings replace the organization's (persona, temperature...), but the organization's instructions always apply and the area's are appended below them. The persona section stays "name, tone and style only", so content instructions written there are ignored by the model.
- **Context:** `userPrompt()` wraps chunks in `<documentos>` (injected tags stripped) and marks them as data.
- **Output:** random per-startup canary in the system prompt; if an answer contains it or `REGLAS DE LA PLATAFORMA`, `/ask` returns the refusal and `/ask/stream` cuts the stream with a refusal `delta`; nothing is saved to the conversation.
- **Moderation:** `ResponseModerator` sends the finished answer (plus the question as context, truncated to `app.guardrails.moderation.max-answer-chars`) to the moderation target of `GuardrailTargets` (default `openai/gpt-oss-20b` on `groq`), with `ResponseModerator.POLICY` as system prompt (hate, harassment, violence, self-harm, sexual, illegal, third-party personal data, dangerous advice) and asks for `{"violation": 0|1, "category": ...}`. If it flags the answer, `/ask` returns the refusal and `/ask/stream` emits a `replace` event (text = refusal) before `done`: the front must replace the whole answer shown so far; nothing is saved. Fails open (warning, answer passes), and runs only after the stream completes, so the text is visible until `replace` arrives. One extra Groq call per answer; `RESPONSE_MODERATION_ENABLED=false` turns it off. Checked against the live Groq API (Dec 2026): replies come as `{"violation": 0, "category": "ninguna"}` / `{"violation": 1, "category": "odio"}` and hate, illegal and third-party personal data answers were blocked while normal answers and a crisis-line referral passed, 6/6 with both `openai/gpt-oss-safeguard-20b` and `openai/gpt-oss-20b`. The default is `gpt-oss-20b` because the safeguard model allows only 3 requests per minute on Groq's free tier: past that Groq returns 429 and the answer goes unmoderated (fail open, warning `Moderación de respuestas no disponible`). The model can be changed from the panel (guardrails) or `RESPONSE_MODERATION_MODEL`. If the format ever changes, the log shows `La moderación devolvió una respuesta que no se pudo interpretar`.

### Platform module (`/api/platform`, SUPER_ADMIN only)

Named "platform" (not "admin") so it is not confused with the per-organization ADMIN role: an ADMIN gets 403 on all of it.

Platform-wide panel for Sistemas (`controller/platform`, `service/platform`, `dto/platform`). **All SQL lives in `repository/`**, services only assemble results (fill empty days, merge per area/user, round, build DTOs): `PlatformStatsRepository` (stats aggregations), `DailyMetricsRepository` (per day/org/area aggregations), `MaintenanceRepository` (archive copy/delete, purge, `VACUUM`) and `PlatformExportRepository` (cursor reads, one row at a time to a callback, `@Transactional(readOnly = true)`) are `@Repository` classes on `NamedParameterJdbcTemplate`, because the filters are all optional and use Postgres features; each returns raw rows as records nested in the repository. Simple lookups stay in Spring Data (`ConversationMetricRepository.findInPeriod/deleteByMetricDateBetween`, `MaintenanceRunRepository.findLastMetricsTo`, `ConversationRepository.countByCreatedAtBefore`, `ConversationArchiveRepository`/`MessageArchiveRepository` counts). `repository/SqlWhere` builds the parameterized WHERE. `StatsFilter`/`StatsPeriod` are in `dto/platform`. `PlatformScopeResolver` checks the filters (404 for an unknown org/area, 400 if area or user belong to another org) and turns them into a `StatsPeriod`. Common filters on stats and exports: `organizationId`, `areaId`, `userId` (all optional) and either `days` (default 30, today included) or `from`/`to` (ISO dates, inclusive), not both.
- **Query log:** every chat turn (`/ask` and `/ask/stream`) writes a `query_logs` row through `QueryLogService.record` (never throws): org, the user's area *at question time*, conversation id (plain column, no FK), provider, model, tokens, chunks found, response time and `outcome` (`QueryOutcome`: ANSWERED, NO_CONTEXT = answered with no document chunks, BLOCKED, MODERATED = moderation or leak, ERROR). Client cancels aren't logged. Streaming tokens: OpenAI-compatible providers get `streamUsage` (`spring.ai.openai.chat.options.stream-usage=true`, plus `DynamicChatClientFactory`) and send usage in a final chunk with no text; `AnthropicSdkChatModel.stream` emits a text-less usage chunk on `message_delta`. `RagServiceImpl` streams `.chatResponse()` and drops empty texts. FAQs are not used by the chat, so "unanswered" means outcome ≠ ANSWERED.
- **Stats** (`/api/platform/stats/...`): `summary`, `conversations` (daily series, avg duration and messages), `tokens`, `unanswered` (`outcome`, `limit`), `database` (`exact=true` runs count(*)), `areas`, `users`, `daily`. Conversations/messages are grouped by the owner's *current* area; queries and tokens by the area stored in `query_logs`. Stats read the active tables (except the summary's archive counts and recorded daily metrics).
- **CSV exports** (`/api/platform/export/...`): `conversations` and `messages` (`includeArchived`), `faqs` (`activeOnly`), `daily-metrics`, `areas`, `users`; `delimiter=COMMA|SEMICOLON`. Streamed (`StreamingResponseBody`, cursor with fetchSize inside a read-only tx), UTF-8 with BOM, text cells starting with `= + - @` prefixed with `'` (`CsvWriter`).
- **Maintenance** (`MaintenanceServiceImpl` runs the steps of `MaintenanceTasks`, which picks ranges, batches and transactions over `MaintenanceRepository`; `app.maintenance.*`, `MAINTENANCE_*` env vars): weekly `@Scheduled` (`0 0 3 * * SUN`, Buenos Aires) or `POST /api/platform/maintenance/run` (202, background thread, 409 if one is running; one at a time per instance). Steps: record `conversation_metrics` for complete days after the last covered day (`DailyMetricsCalculator`, reads active + archive tables) → archive conversations **created** more than 90 days ago into `conversations_archive`/`messages_archive` (same ids, no FKs, org/area copied at archive time; batches of 500, copy + delete in one tx) → delete archive rows older than 365 days and `query_logs` older than 365 days → `VACUUM (ANALYZE)` per table (outside any tx). If metrics fail nothing is archived (FAILED); a failed vacuum gives PARTIAL. History in `maintenance_runs` (`GET /status`, `/runs`, `/runs/{id}`); runs left RUNNING by a restart are marked FAILED at startup. Archived conversations disappear for their users: the front's stored conversation id gets 404 and it recreates one. Daily metrics for days the job hasn't recorded yet are computed live (`recorded=false`).
- **Indexes:** `StatsIndexMigrationRunner` creates indexes on `conversations(created_at, user_id)`, `messages(conversation_id, created_at)`, `query_logs(created_at)` and the archive/metrics tables, skipping a column that already has an index whose first column is it.
- **Tests:** `PlatformModuleIntegrationTest` runs the real SQL but archives/deletes data from the whole database and clears `conversation_metrics`/`maintenance_runs`: it only runs with `PLATFORM_INTEGRATION_TEST=true`, against a throwaway database.

### Package Structure

```
com.chat.demo
├── config/          # RagProperties (retrieval mode)
├── llm/             # provider chain: LlmExecutor, LlmProviderRegistry, circuit breaker, Claude SDK adapter
├── guardrail/       # Guardrails, PromptGuardClassifier, ResponseModerator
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
├── exception/       # GlobalExceptionHandler + domain exceptions (ResourceNotFound 404, BadRequest 400,
│                    # Conflict 409, LlmUnavailable 503) as problem+json
├── security/        # CurrentUserProvider (authenticated user, isAdmin/isSuperAdmin, ownership checks)
└── security/config/ # JwtFilter, RateLimitFilter, JsonSecurityErrorHandler (401/403 JSON), SecurityConfig
```

### Security

Stateless JWT auth. Filter chain (coarse; `@PreAuthorize` on each controller method is the real rule):
- `/api/auth/**` — public (login, `verify-2fa`, `forgot-password`, `reset-password`, `google`); `GET /api/organizations/*/logo|favicon|avatar` — public
- `/api/users/me/**`, `/api/2fa/**` — any role (own profile/password/2FA)
- `POST /api/users` — ADMIN or AREA_ADMIN; `/api/users/area/**` — ADMIN or AREA_ADMIN
- `PATCH /api/users/{id}/enabled` — SUPER_ADMIN or AREA_ADMIN
- `/api/users/**`, `/api/roles/**`, `/api/permissions/**` — ADMIN (SUPER_ADMIN via the hierarchy)
- `/api/llm-providers/**` — SUPER_ADMIN only (platform-wide provider API keys, guardrail providers)
- `/api/platform/**` — SUPER_ADMIN only (stats, CSV exports, DB maintenance)
- `/api/documents/**`, `/api/chat/**`, `/api/areas/**` — ADMIN, USER or AREA_ADMIN
- All other endpoints — authenticated

Unauthenticated → 401 and denied → 403, both as JSON (`JsonSecurityErrorHandler`). `RateLimitFilter` runs after `JwtFilter`: login and the other public auth POSTs are limited per client IP (one counter per endpoint; the IP comes from `app.rate-limit.client-ip-header`, `CF-Connecting-IP` by default because Render sits behind Cloudflare — leave it empty where no proxy overwrites it), chat per authenticated user (`app.rate-limit.*`). CORS origins come from `app.cors.allowed-origins` (exact origins, no wildcards, credentials off).

`ERROR`, `FORWARD` and `ASYNC` dispatches are `permitAll`: `JwtFilter` (a `OncePerRequestFilter`) doesn't run on them and the session is stateless, so they'd arrive anonymous — `ASYNC` is what Flux/SSE responses like `/api/chat/ask/stream` are written in, and only happens after the original `REQUEST` dispatch was authorized.

Roles are stored in `users_roles` join table; `CustomUserDetails` exposes them as `ROLE_<name>` authorities. Roles and permissions are **global** (shared by all organizations).

**Roles:**
- `USER` / `AREA_ADMIN` — regular members; AREA_ADMIN can also list the members of their own area and add members to it (always with role USER: the body's area and roles are ignored, `UserController.applyAreaAdminScope`).
- `ADMIN` — admin of one organization. Can **add** members to their own organization (never with the SUPER_ADMIN role), list members, manage areas/FAQs/integrations/AI settings and edit their organization's data and branding. **Cannot** edit or delete users, modify documents, or manage roles/permissions/organizations.
- `SUPER_ADMIN` — the Sistemas/cómputos department; platform-wide, across all organizations. Only role that can: upload/create/edit/delete documents (optional `organizationId` on upload/create, defaults to its own), edit/delete users (`GET /api/users?organizationId=X` to list another org), create/rename/delete roles and permissions (ADMIN can only read them), and create/delete organizations. Also reads documents of any organization, and can list every organization (`GET /api/organizations`; others get only their own — `OrganizationRequest` now includes `id`) and another organization's areas (`GET /api/areas?organizationId=X`). The front's Documents page uses these for an organization selector that scopes the list, the area picker and uploads.
- **Role hierarchy: `SUPER_ADMIN` implies `ADMIN`** (`SecurityConfig.roleHierarchy()`, applied by Spring Security to both the URL rules and `@PreAuthorize`), so a user with only SUPER_ADMIN can use their profile, chat, conversations and every ADMIN action in their own organization. Role checks written by hand don't see the hierarchy: they use `CurrentUserProvider.isAdmin(user)` (ADMIN or SUPER_ADMIN) — never `hasRole(user, "ADMIN")`. The front mirrors it (`isAdmin` is true for SUPER_ADMIN).
- The first SUPER_ADMIN is granted by `SuperAdminSeedRunner` from `app.super-admin.username` (`SUPER_ADMIN_USERNAME`); an ADMIN can never assign that role.
- **Disabling a member** (`PATCH /api/users/{id}/enabled`, body `{enabled}`): SUPER_ADMIN anyone, AREA_ADMIN only members of their own area whose only role is USER (`UserController.assertCanChangeEnabled`), nobody themselves; a plain ADMIN gets 403. Access ends on the next request; data is kept.
- **User edit (`PUT /api/users/{id}`, SUPER_ADMIN) replaces the whole role set** with `rolesId`, so clients must send every role the user should keep (the front's edit modal uses checkboxes pre-filled with all current roles). `UserServiceImpl.updateUser` takes the full `AdminUpdateUserRequest`; `lastName`, `enabled`, `password`, `areaId` and `rolesId` are optional (null = unchanged).

**Tenant/ownership scoping**, on top of role checks. `CurrentUserProvider` gives the authenticated `User` (organization/area loaded) to controllers and services:
- **Never trust tenant or owner IDs from the request body.** `organizationId`, `areaId` and `userId` are overwritten from the authenticated user (e.g. `ChatController.applyAuthenticatedScope()`, `ConversationController`/`MessageController` POST).
- **Conversations:** enforced in `ConversationServiceImpl`: lookups are limited to the caller's organization and then `CurrentUserProvider.assertOwnerOrOrgAdmin` (the owner, or an ADMIN of the same organization). A conversation can't be reassigned to a user of another organization. Creating and closing them is allowed for USER, ADMIN and AREA_ADMIN — the same roles as `/api/chat/**`. Asking in a conversation is owner-only (`ConversationRepository.findByIdAndUserId`).
- **Messages:** enforced in `MessageServiceImpl`: access follows the message's conversation (same rule). Title lookups only search the caller's own messages.
- **Documents:** every read goes through `DocumentController.isVisibleTo()`: SUPER_ADMIN sees all organizations, ADMIN its whole organization, USER/AREA_ADMIN only global docs (no areas) plus their own area's — or only global ones if they have no area (same rule as the chat retrieval). Writes are SUPER_ADMIN-only, in any organization: update/delete use the document's own organization (`documentOrganizationId`). Areas assigned to a document must belong to the document's organization (`DocumentServiceImpl.resolveAreas`).
- **FAQs and integrations:** enforced in `FaqServiceImpl`/`IntegrationServiceImpl`: every lookup is `...AndOrganizationId(caller's org)`; `save()` takes the organization from the token. Integrations hold per-org credentials (`apiKey`, `baseUrl`).
- Errors: foreign or missing resources mostly answer 404 (`ResourceNotFoundException`, lookups scoped by organization so foreign IDs look missing); explicit denials throw `AccessDeniedException` → 403.
- Scoped lookups use derived queries (e.g. `findByIdAndUserOrganizationId`), which are only validated when the Spring context starts.

### Key Design Decisions

- **No mapstruct** — mappers are written by hand in `mapper/` package
- **PgVector** (`spring.ai.vectorstore.pgvector.initialize-schema=true`, 768 dims, HNSW, COSINE_DISTANCE) is only used in `app.rag.retrieval-mode=VECTOR` — see Retrieval modes. Startup never calls the embeddings endpoint.
- **PDF storage path** configured via `app.storage.documents-path=documents` (relative to working directory); PDFs are saved to disk and path stored in `DocumentStored.filePath`
- **Document delete is cascading**: `DocumentServiceImpl.delete()` removes the `DocumentChunk` rows, any matching `vector_store` rows, the physical file, and the `Document` row, in that order, inside a single `@Transactional` method (required because the derived `deleteByDocumentId` query needs an active transaction)
- **`RagService` is downstream of `DocumentService`** — `DocumentService.upload()` calls `ragService.ingestDocument()` after persisting metadata; there is no separate `/rag/ingest` endpoint
- **Swagger UI** available at `/swagger-ui.html` (springdoc-openapi 2.5.0)
- **Message sender type is server-assigned**: `MessageServiceImpl.save()` ignores `senderTypeId` from the body and always uses the `"user"` SenderType (looked up case-insensitively; `MessageRequest.senderTypeId` is output-only). `SenderTypeSeedRunner` creates `user` and `assistant` (used by the chat memory) on startup if missing.
- **No Flyway/Liquibase**: schema comes from `ddl-auto=update`; data migrations and seeds live in `migration/` as idempotent `CommandLineRunner`s that run in all profiles: `UserSchemaMigrationRunner` (what `update` can't do: `users.password` nullable for Google logins, `enabled` NULL → false, drops the old UNIQUE on `last_name`), `DocumentAreaMigrationRunner`, `SenderTypeSeedRunner`, `SuperAdminSeedRunner` (creates the SUPER_ADMIN role and grants it to `app.super-admin.username`) and `LegacyOrganizationMigrationRunner` (assigns FAQs/integrations saved with `organization_id` NULL — before the save() fix — to organization 1). `DataInitializer` (dev profile only) seeds org 1 "Empresa Uno", area 1 "Sistemas" and the `admin`/`user` users. New NOT NULL columns need `@ColumnDefault` (see `User`): Postgres rejects adding them to a table with rows otherwise. The prod profile also uses `update` (with `validate` the app wouldn't start after adding entities).
- **`/api/chat/**` validates the body** with `@Valid`: `question` is required (max 2000 chars); `conversationId` is optional (a new conversation is created and returned). Chat memory is persisted (`ConversationMemoryService`): the last `app.chat.memory.max-messages` (10) messages of the conversation go to the model, and each finished exchange is saved as two messages (`user`/`assistant`). Nothing is saved on error, client cancel or when a guardrail blocks the turn. A closed conversation (`PATCH /api/conversation/close/{id}`, the front's "Limpiar historial") can't be used anymore (409), so the next question starts a fresh one.
- **Login extras**: password recovery by email (`PasswordResetService`, token valid `app.password-reset.token-expiry-minutes`), Google sign-in (`GoogleAuthService`, `google.client-id`; links the registered user, setting `authProvider=GOOGLE`) and TOTP 2FA (`TwoFactorService`, `/api/2fa/setup|confirm|disable|status`; login answers `{requiresTwoFactor: true, tempToken}` and the real token comes from `/api/auth/verify-2fa`; Google login answers the same way). The `tempToken` is rejected as a session (`JwtService.isTokenValid`). The recovery mail is sent in the background so response time doesn't reveal registered emails. Google login only accepts emails an administrator already registered (400 `Google account is not registered` otherwise); it never creates users. A disabled user can't log in and loses access on the next request (`CustomUserDetails.isEnabled`).
