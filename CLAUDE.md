# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Spring Boot 3.3.5 backend for a multi-tenant chatbot platform with RAG (Retrieval-Augmented Generation). Organizations upload PDF documents that are chunked and used as context for AI-powered chat. Currently using Groq's API via OpenAI-compatible endpoint (free tier for development), with pgvector/OpenAI embeddings integration commented out pending OpenAI credits.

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
```

## Required Environment Variables

```
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/chatbotdb
SPRING_DATASOURCE_USERNAME=postgres
SPRING_DATASOURCE_PASSWORD=<password>
GROQ_API_KEY=<key>
JWT_SECRET=<base64 secret>   # required: JwtService fails to start without it
SUPER_ADMIN_USERNAME=<user>  # optional: user granted SUPER_ADMIN on startup (dev defaults to "admin")
# Future: OPENAI_API_KEY=<key>
```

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

**Current state (Groq, no embeddings):**
```
POST /api/documents/upload
  → DocumentServiceImpl.upload()     # saves file to disk, persists metadata
  → RagService.ingestDocument()      # reads PDF, chunks with TokenTextSplitter
  → DocumentChunk saved to Postgres  # chunks stored in SQL (no vectors yet)

POST /api/chat/ask/stream  (SSE, what the front uses)  |  POST /api/chat/ask  (single JSON response)
  → ChatController.applyAuthenticatedScope()  # org/area/user taken from the JWT, never the body;
                                              # conversationId required and must be the caller's
  → ChatServiceImpl → RagServiceImpl.ask()/askStream()
  → searchRelevantChunks(question, orgId, areaId)  # keyword retrieval (no similarity search)
  → Groq API (openai/gpt-oss-120b by default, overridable via GROQ_MODEL env var;
    llama-3.3-70b-versatile was shut down by Groq on 2026-08-16)
```

**Planned full pipeline (requires a real embeddings provider):**
- pgvector schema init and the `VectorStore` bean are already active; `RagServiceImpl` just needs `ingestDocument()`/`searchRelevantChunks()` switched back to `vectorStore.add()`/`similaritySearch()` (currently commented out — see Key Design Decisions)
- Groq does not serve embeddings, so this is blocked on either OpenAI credits (`spring.ai.openai.embedding.options.model=text-embedding-3-small` or similar, `OPENAI_API_KEY`) or a free alternative (e.g. local Ollama, HuggingFace inference)
- Documents ingested while retrieval is keyword-based have no `vector_store` rows — they'd need re-upload once semantic search is reactivated

### Package Structure

```
com.chat.demo
├── config/          # AIConfig (ChatClient bean)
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
- **PgVector autoconfiguration is enabled** (`spring.ai.vectorstore.pgvector.initialize-schema=true`, 768 dims, HNSW, COSINE_DISTANCE) and the `vector_store` table exists in Postgres, but `RagServiceImpl` does **not** call `vectorStore.add()`/`similaritySearch()` — an attempt to use Groq's `nomic-embed-text-v1.5` as embedding model failed with `404 model_not_found` (Groq's OpenAI-compatible endpoint only serves chat/completions, not embeddings). Retrieval stays keyword-based (`RagServiceImpl.searchRelevantChunks()`: org-global chunks plus the user's area, scored by keyword matches) until a real embeddings provider (OpenAI w/ credits, or a free alternative) is wired in.
- **PDF storage path** configured via `app.storage.documents-path=documents` (relative to working directory); PDFs are saved to disk and path stored in `DocumentStored.filePath`
- **Document delete is cascading**: `DocumentServiceImpl.delete()` removes the `DocumentChunk` rows, any matching `vector_store` rows, the physical file, and the `Document` row, in that order, inside a single `@Transactional` method (required because the derived `deleteByDocumentId` query needs an active transaction)
- **`RagService` is downstream of `DocumentService`** — `DocumentService.upload()` calls `ragService.ingestDocument()` after persisting metadata; there is no separate `/rag/ingest` endpoint
- **Swagger UI** available at `/swagger-ui.html` (springdoc-openapi 2.5.0)
- **Message sender type is server-assigned**: `MessageServiceImpl.save()` ignores `senderTypeId` from the body and always uses the `"user"` SenderType (looked up case-insensitively; `MessageRequest.senderTypeId` is output-only). `SenderTypeSeedRunner` creates that row on startup if missing — `sender_types` was empty in both local and deploy.
- **No Flyway/Liquibase**: schema comes from `ddl-auto=update`; data migrations and seeds live in `migration/` as idempotent `CommandLineRunner`s that run in all profiles: `DocumentAreaMigrationRunner`, `SenderTypeSeedRunner`, `SuperAdminSeedRunner` (creates the SUPER_ADMIN role and grants it to `app.super-admin.username`) and `LegacyOrganizationMigrationRunner` (assigns FAQs/integrations saved with `organization_id` NULL — before the save() fix — to organization 1). `DataInitializer` (dev profile only) seeds org 1 "Empresa Uno", area 1 "Sistemas" and the `admin`/`user` users.
- **`/api/chat/**` validates the body** with `@Valid`: `question` and `conversationId` are required (400 if missing). RAG chat memory (in-memory `MessageWindowChatMemory`, last 10 messages) is keyed by conversation (`"conversation-" + conversationId`), so a new conversation starts with no history; closing (`PATCH /api/conversation/close/{id}`, which the front's "Limpiar historial" calls) or deleting a conversation clears its memory via `RagService.clearConversationMemory`. `askStream` uses the same per-conversation memory: it sends the history and stores the question plus the full streamed answer only when the stream completes (nothing on error or client cancel).
