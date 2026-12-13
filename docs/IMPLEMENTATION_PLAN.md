# Step-by-Step Implementation Plan
## Intent-Based Natural Language POST API Platform

**Reference Specs:** [TECHNICAL_PRD.md](file:///c:/Users/abhis/workspace/ai-pro/docs/TECHNICAL_PRD.md) (`TPRD-001`) · [PRD_ANALYSIS.md](file:///c:/Users/abhis/workspace/ai-pro/docs/PRD_ANALYSIS.md)  
**Target Stack:** Java 21 LTS (Virtual Threads), Spring Boot 3.4.x, Maven, H2 In-Memory DB (`MODE=PostgreSQL` for local/dev, PostgreSQL 16 ready for prod), Caffeine (local locks/cache, Redis 7 ready for prod), JSON Schema Draft 2020-12, Resilience4j, OpenTelemetry / Micrometer.

---

## Phase Ordering Rationale (Dependency-Driven Achievability)

Your initial draft listed LLM integration before DB/intent definitions. To eliminate throwaway stubs and make **every phase independently buildable, testable, and verifiable**, the phases are ordered along strict dependency lines:

```mermaid
flowchart LR
    P0["Phase 0\nProject Infrastructure\n& Module Setup"] --> P1["Phase 1\nGeneral Intents Catalog\n& H2 In-Memory DB"]
    P1 --> P2["Phase 2\nLLM Provider SPI &\nComplete LLM Call"]
    P2 --> P3["Phase 3\nREST API, Prompt/Schema\nValidation & Policy Gates"]
    P3 --> P4["Phase 4\nEnd-to-End Integration,\nState Machine & Verification"]
```

| Phase | Name | Why This Order? | Deliverable / Achievable Milestone |
|---|---|---|---|
| **Phase 0** | **Project Infrastructure, Folder & Module Setup** | Establishes build, Java 21 Virtual Threads, package boundaries, profiles, and ArchUnit guardrails before any feature code is written. | App compiles, boots on `:8080`, Swagger UI & `/actuator/health` respond `200`, ArchUnit tests pass. |
| **Phase 1** | **General-Use-Case Intents & H2 In-Memory DB Setup** | Both the LLM prompt builder (Phase 2) and JSON Schema validator (Phase 3) depend on concrete capability definitions, schemas, and persistence entities. H2 in PostgreSQL-compatibility mode gives zero-Docker local execution. | 4 general enterprise intents + JSON Schemas loaded into H2 on boot; all 8 platform tables + demo domain tables verified via JPA & Flyway tests. |
| **Phase 2** | **LLM Provider SPI & Complete LLM Call Implementation** | With real catalog schemas ready from Phase 1, we can build the real prompt builder, PII pseudonymizer, structured-output HTTP call, Resilience4j guardrails, and an offline mock provider without dummy fixtures. | Real (OpenAI-compatible / Gemini) & Mock `LlmProvider` execute structured calls with token accounting, timeouts, circuit breaker, and WireMock integration tests. |
| **Phase 3** | **REST API Design, Schema Validation & Policy Engine** | Combines Phase 1 schemas + Phase 2 LLM output into the versioned REST endpoints, RFC 9457 error contracts (`NL-001`–`NL-014`), and deterministic 5-stage validation/AuthZ pipeline. | OpenAPI 3.1 contract, all 5 endpoints, JSON Schema Draft 2020-12 validator, Pre-Clarification BOLA AuthZ, and contract/security tests pass. |
| **Phase 4** | **Full Integration, State Machine, Confirmation, Idempotency & E2E Testing** | Wires all components through `IntentOrchestrator`: multi-turn clarification, cryptographic confirmation, idempotency, real H2 domain adapters, reconciliation, outbox auditing, and golden/adversarial evaluation. | Complete end-to-end runnable NL POST API verified across happy path, clarification, confirmation, cancellation, idempotency, and prompt-injection tests. |

> **Local-First, Prod-Ready Profile Strategy:**
> - `local` profile (default): **H2 in-memory** (`jdbc:h2:mem:nlapi;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`), **Caffeine** in-memory lock/cache/PII vault, optional **Mock or Live LLM**, and simplified local JWT/header auth.
> - `prod` profile: swaps only configuration/adapter beans to **PostgreSQL 16**, **Redis 7**, **OAuth2 JWKS**, and **Live Enterprise LLM** — zero business-logic changes.

---

## Phase 0: Code Infrastructure, Project Folder & Modules Setup

**Goal:** Stand up a clean, modular Spring Boot 3.4 / Java 21 codebase with enforced architecture boundaries and zero-config local startup.

### Step 0.1 — Maven Build & Dependency Setup (`pom.xml`)
- Initialize Maven project (`com.example:nl-post-api:0.1.0-SNAPSHOT`, Java 21, Spring Boot parent `3.4.x`).
- Add core starters and libraries:
  - `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, `spring-boot-starter-security`, `spring-boot-starter-actuator`
  - `com.h2database:h2` (runtime for `local`/`test`) + `org.postgresql:postgresql` (runtime for `prod`)
  - `org.flywaydb:flyway-core` (for portable SQL migrations)
  - `com.networknt:json-schema-validator` (JSON Schema Draft 2020-12)
  - `io.github.resilience4j:resilience4j-spring-boot3` + `spring-boot-starter-aop`
  - `com.github.ben-manes.caffeine:caffeine` (local cache/lock/rate-limit store)
  - `org.springdoc:springdoc-openapi-starter-webmvc-ui` (OpenAPI 3.1 + Swagger UI)
  - `io.micrometer:micrometer-tracing-bridge-otel` (tracing hooks)
  - Test dependencies: `spring-boot-starter-test`, `spring-security-test`, `com.tngtech.archunit:archunit-junit5`, `org.wiremock:wiremock-standalone`

### Step 0.2 — Modular Folder & Package Scaffolding
Create the clean modular-monolith folder structure inside `c:\Users\abhis\workspace\ai-pro`:

```text
ai-pro/
├── pom.xml
├── README.md
├── docs/
│   ├── PRD_ANALYSIS.md
│   ├── TECHNICAL_PRD.md
│   └── IMPLEMENTATION_PLAN.md
└── src/
    ├── main/
    │   ├── java/com/example/nlapi/
    │   │   ├── NlApiApplication.java
    │   │   ├── api/              # Controllers, DTOs, RFC 9457 Advice, Correlation Filter
    │   │   ├── application/      # IntentOrchestrator, StateMachine, ClarificationMerger, Reconciliation
    │   │   ├── catalog/          # CapabilityDescriptor, CatalogLoader, Selector, KillSwitch
    │   │   ├── llm/              # LlmProvider SPI, PromptRegistry, Gemini/OpenAI & Mock adapters
    │   │   ├── privacy/          # PiiSanitizer, TokenVault (InMemory / Redis SPI)
    │   │   ├── policy/           # 5-Stage ValidationPipeline, JsonSchemaValidator, ConfidenceRouter
    │   │   ├── security/         # CallerContext, Auth Filter/JWT, ConfirmationTokenService
    │   │   ├── execution/        # CapabilityAdapter SPI, IdempotencyService, Demo Domain Adapters
    │   │   ├── persistence/      # JPA Entities, Repositories, Transaction helpers
    │   │   ├── audit/            # AuditEvent, OutboxWriter, OutboxRelay
    │   │   ├── observability/    # Metrics, Tracing helpers, MDC filter
    │   │   └── config/           # Properties, Virtual Threads, Resilience4j, Security, OpenAPI
    │   └── resources/
    │       ├── application.yml
    │       ├── application-local.yml
    │       ├── application-prod.yml
    │       ├── db/migration/     # Flyway SQL migrations (H2 PostgreSQL-mode compatible)
    │       ├── catalog/          # Capability YAML descriptors + JSON Schemas
    │       └── prompts/v1/       # Versioned system & repair prompt templates
    └── test/
        ├── java/com/example/nlapi/
        │   ├── ArchitectureBoundaryTest.java
        │   └── ... (unit, contract, integration, security, eval tests)
        └── resources/
            ├── application-test.yml
            └── eval/             # Golden dataset & adversarial prompt-injection fixtures
```

### Step 0.3 — Base Configuration & Cross-Cutting Infrastructure
- Configure `application.yml` and `application-local.yml`:
  - Enable Java 21 Virtual Threads (`spring.threads.virtual.enabled=true`).
  - Configure H2 in-memory console (`/h2-console`, dev profile only) and HikariCP bounds.
  - Define typed `@ConfigurationProperties(prefix = "nlapi")` (`NlApiProperties`).
  - Add `CorrelationIdFilter` (reads/generates `X-Correlation-ID` ULID/UUID, sets MDC + response header).
- Implement `ArchitectureBoundaryTest` (ArchUnit):
  - `api` cannot access `llm`, `persistence`, or `execution` directly.
  - `llm` cannot access `execution`, `security` auth decisions, or `persistence`.
  - `execution` adapters can only be invoked by `application`.

### Phase 0 Verification & Exit Criteria
- [ ] `mvn test` passes including `ArchitectureBoundaryTest` and `contextLoads`.
- [ ] `mvn spring-boot:run` starts cleanly in `< 5s` with `local` profile.
- [ ] `GET /actuator/health` returns `UP` and `/swagger-ui.html` loads.

---

## Phase 1: General-Use-Case Intent Catalog & H2 In-Memory Database Setup

**Goal:** Define a realistic, general-purpose set of 4 enterprise intents covering every platform workflow (read, clarification, write, high-risk confirmation), plus the full H2 in-memory persistence schema and demo domain tables.

### Step 1.1 — Define General-Use-Case Intents (Capability Catalog)
Design 4 domain-neutral, immediately relatable capabilities under `src/main/resources/catalog/` that exercise every requirement in PRD-001:

| # | Capability ID | Version | Risk | Confirmation | Idempotency | Workflows Exercised |
|---|---|---|---|---|---|---|
| 1 | `orders.search` | `1.0` | `LOW` | `NEVER` | Optional | Simple read-only search with optional filters (`status`, `minAmount`, `dateRange`). |
| 2 | `orders.get_status` | `1.0` | `LOW` | `NEVER` | Optional | Required field (`orderId`) → tests **Clarification** (`AWAITING_INPUT`) & **Resource AuthZ** (BOLA check). |
| 3 | `tickets.create` | `1.0` | `MEDIUM` | `NEVER` | **Required** | Reversible write (`subject`, `category`, `priority`, `description`) → tests **Schema validation** & **Idempotency**. |
| 4 | `orders.create` | `1.0` | `HIGH` | `ALWAYS` (or conditional on total ≥ ₹5,000) | **Required** | High-impact mutation (`productId`, `quantity`, `deliveryType`, `deliveryAddressId`) → tests **Clarification + Precondition Snapshot + Explicit Confirmation (`CONFIRM`/`CANCEL`)**. |

Create for each capability:
- Declarative YAML descriptor (`orders-search.yml`, `orders-get-status.yml`, `tickets-create.yml`, `orders-create.yml`).
- Strict JSON Schema Draft 2020-12 input contract (`additionalProperties: false`, enums, min/max, regex patterns).

### Step 1.2 — H2 In-Memory Database & Flyway Migrations
Create H2-compatible (PostgreSQL mode) Flyway migrations in `src/main/resources/db/migration/`:
- **`V1__platform_schema.sql`**: All 8 platform tables from TPRD-001 §9.1 (using portable SQL types: `VARCHAR`, `TEXT`/JSON, `TIMESTAMP WITH TIME ZONE`, `BIGINT` optimistic lock `version`, `UNIQUE` constraints):
  1. `capability_versions`
  2. `nl_requests`
  3. `idempotency_records`
  4. `interpretation_turns`
  5. `confirmation_records`
  6. `execution_records`
  7. `audit_outbox_events`
  8. `model_evaluations`
- **`V2__demo_domain_schema_and_seed.sql`**: In-memory demo domain tables so adapters execute real SQL queries/writes during local testing:
  - `demo_products` (e.g., `P501` Wireless Mouse ₹1,200, `P502` Mechanical Keyboard ₹4,500, `P503` 4K Monitor ₹24,000, stock counts)
  - `demo_orders` (seeded orders owned by `user-1` and `user-2` in `tenant-a` and `tenant-b` — enables real BOLA/tenant isolation tests!)
  - `demo_tickets` (support tickets table)
  - `demo_addresses` (default/home/office delivery addresses per user)

### Step 1.3 — JPA Entities, Repositories & Catalog Loader
- Implement JPA entities and Spring Data repositories in `com.example.nlapi.persistence`.
- Implement `CatalogBootstrapLoader` (`ApplicationRunner`) that reads YAML + JSON Schema files from `classpath:catalog/`, computes SHA-256 checksums, and upserts into `capability_versions` on startup.
- Implement `CapabilityRegistry` backed by Caffeine cache with runtime `killSwitch` (`ACTIVE` / `DISABLED`) support and `CapabilitySelector` (`DirectAllowlistSelector` filtering by `tenantId` + caller `scopes`).

### Phase 1 Verification & Exit Criteria
- [ ] Flyway `V1` and `V2` run cleanly against H2 in-memory on boot (`mvn test`).
- [ ] Repository tests verify unique constraints (`idempotency_records`, `confirmation_records.token_hash`), optimistic locking (`nl_requests.version`), and tenant-scoped queries.
- [ ] `CatalogBootstrapLoader` loads all 4 capabilities + JSON schemas and `CapabilitySelector` filters them correctly by caller scope and kill-switch status.

---

## Phase 2: LLM Provider SPI, Prompting & Complete LLM Call Implementation

**Goal:** Build the complete, production-grade LLM invocation subsystem — vendor-neutral SPI, prompt builder with injection framing, PII pseudonymization, structured-output HTTP call, Resilience4j fault tolerance, and a deterministic mock provider for offline testing.

### Step 2.1 — Provider-Agnostic SPI & Models (`com.example.nlapi.llm`)
- Implement `LlmProvider` interface, `LlmInterpretationRequest`, `LlmInterpretationResponse`, `FinishReason`, and typed exceptions (`LlmTransientException`, `LlmNonRetryableException`, `LlmStructuredOutputException`).
- Define canonical `LlmPlanProposal` record matching TPRD-001 §6.3 (`decision`, `capabilityId`, `capabilityVersion`, `arguments`, `missingFields`, `ambiguities`, `clarificationQuestion`, `confidence`, `summary`).

### Step 2.2 — Prompt Registry & Anti-Injection Framing
- Create versioned prompt templates under `src/main/resources/prompts/v1/`:
  - `system-interpret.txt`: Immutable role rules, explicit untrusted-data policy, decision definitions, output contract.
  - `repair-json.txt`: Minimal deterministic repair prompt passing only JSON Schema violation paths.
- Implement `PromptRegistry`:
  - Computes and caches SHA-256 `promptChecksum` at startup.
  - Renders caller-allowed capability descriptors + compact JSON Schemas + 2 examples per capability.
  - Wraps user intent and clarification text in random per-request nonce delimiters (`<user_intent_7f3a>...</user_intent_7f3a>`) and escapes delimiter collisions.

### Step 2.3 — PII Sanitizer & Ephemeral Token Vault (`com.example.nlapi.privacy`)
- Implement `PiiSanitizer` + `TokenVault` SPI (`InMemoryTokenVault` using Caffeine 20m TTL for `local`, Redis-ready interface for `prod`):
  - **Class A (Hard Drop/Block):** Credit card PAN (Luhn check), CVV, API keys/Bearer tokens, password patterns → rejects or strips before LLM transmission.
  - **Class B (Reversible Pseudonymization):** Emails, phone numbers, street addresses → replaced with `{{EMAIL_1}}`, `{{PHONE_1}}` before LLM call; detokenized inside the deterministic boundary via `detokenize(requestId, args)`.

### Step 2.4 — Complete LLM Provider Implementations & Resilience4j
1. **Primary Live Provider Adapter (`OpenAiCompatibleLlmProvider` and/or `GeminiLlmProvider`):**
   - Uses Spring 6 `RestClient` backed by JDK `HttpClient` (Virtual-Thread safe, strict connect + read timeouts).
   - Supports native structured JSON Schema output (`response_format: json_schema` / `responseSchema`), `temperature: 0.0`, `max_tokens` cap, and extracts prompt/completion token counts + provider request ID.
   - Configured cleanly via env vars (`NLAPI_LLM_BASE_URL`, `NLAPI_LLM_API_KEY`, `NLAPI_LLM_MODEL`).
2. **Deterministic Local/Test Provider (`MockRuleBasedLlmProvider`):**
   - Activated via `nlapi.llm.provider=mock` (default in tests / when no API key is configured).
   - Deterministically maps sample intents (happy path, missing field, ambiguous, unsupported, malformed JSON simulation, prompt-injection simulation) so developers can run the entire API locally without API costs.
3. **Structured Output Parser & Bounded Repair Wrapper (`LlmInterpretationService`):**
   - Wraps `LlmProvider` with Resilience4j `@CircuitBreaker(name="llmProvider")`, `@Bulkhead(name="llmProvider")`, `@Retry(name="llmTransient")`.
   - Parses raw JSON against the strict envelope schema (`additionalProperties: false`); performs **at most 1 bounded repair retry** on malformed JSON before failing closed (`NL-004`).

### Phase 2 Verification & Exit Criteria
- [ ] Unit tests verify prompt checksum stability, nonce escaping, and PII Class A blocking + Class B round-trip tokenization/detokenization.
- [ ] WireMock integration tests verify live HTTP adapter serialization, token counting, timeout handling, 5xx retry, circuit breaker tripping, and malformed-JSON repair retry -> fail closed.
- [ ] Live smoke test (optional when API key is provided via env var) returns valid `LlmPlanProposal` for all 4 Phase 1 capabilities.

---

## Phase 3: REST API Design, Prompt/Schema Validation & Policy Gates

**Goal:** Build the external REST API layer, uniform response & RFC 9457 error contracts, caller authentication context, and the deterministic 5-stage validation & authorization engine.

### Step 3.1 — REST API Contract, DTOs & RFC 9457 Error Handling (`com.example.nlapi.api`)
- Implement request/response DTOs matching TPRD-001 §5:
  - `SubmitNlRequest` (`intent` 3–2000 chars, `locale`, `context`, `clientMetadata`)
  - `FollowUpRequest` (`responseType`: `CLARIFICATION | CONFIRM | CANCEL`, `value`, `confirmationToken`, `reason`)
  - `NlRequestResponse` (strict uniform envelope with `requestId`, `status`, `intent`, `result`, `nextAction`, `turnCount`, `maxTurns`, `correlationId`, `timestamp`)
- Implement REST Controllers:
  - `POST /api/v1/nl/requests`
  - `POST /api/v1/nl/requests/{requestId}/responses`
  - `GET /api/v1/nl/requests/{requestId}`
  - `GET /api/v1/nl/capabilities`
  - `PATCH /api/v1/admin/capabilities/{id}/versions/{ver}` (kill switch / status toggle)
- Enforce ingress payload limit (`16 KB` → `413`), `Idempotency-Key` header format validation, and `GlobalExceptionHandler` emitting strict RFC 9457 `ProblemDetail` (`application/problem+json`) for all error codes `NL-001` through `NL-014`.

### Step 3.2 — Security & Caller Context (`com.example.nlapi.security`)
- Define immutable `CallerContext(tenantId, principalId, scopes, roles)`.
- Configure Spring Security:
  - `prod` profile: OAuth2 Resource Server JWT validation.
  - `local` / `test` profile: lightweight dev token/header filter (`X-Dev-Tenant`, `X-Dev-Principal`, `X-Dev-Scopes`) or local signed JWT so developers & Swagger UI can easily switch users/tenants to test RBAC & BOLA!
- Implement `RateAndTokenBudgetLimiter` (in-memory Bucket4j/Caffeine for `local`, Redis-ready SPI for `prod`) enforcing per-caller RPM and per-tenant daily token caps (`429 NL-014`).

### Step 3.3 — Deterministic 5-Stage Validation & Policy Engine (`com.example.nlapi.policy`)
Implement `ValidationPolicyPipeline` executing strictly in order:
1. **Stage 1 (`CatalogGateValidator`):** Checks capability exists, is `ACTIVE`, not kill-switched, and permitted by `caller.scopes` (`422 NL-001` / `403 NL-006`).
2. **Stage 2 (`PreClarificationResourceAuthorizer`):** Runs **before clarification**! Checks resource ownership for any extracted IDs (e.g., verifies `orderId` in `demo_orders` belongs to `(caller.tenantId, caller.principalId)`). Immediately rejects unauthorized access (`403 NL-006`) without leaking existence.
3. **Stage 3 (`CompletenessAndConfidenceGate`):** Evaluates `missingFields`, `ambiguities`, and capability `autoProceedThreshold` / `clarifyThreshold` against `turnCount < maxTurns` (`200 AWAITING_INPUT` vs `422 NL-001` / `422 NL-013`).
4. **Stage 4 (`DetokenizeAndJsonSchemaValidator`):** Detokenizes `{{PII_*}}` values in ephemeral memory and validates the full arguments map against the pinned **JSON Schema Draft 2020-12** (`additionalProperties: false`, types, ranges, enums, patterns) → `422 NL-005` with safe field violations.
5. **Stage 5 (`DomainInvariantAndConfirmationGate`):** Runs typed `DomainValidator<I>` (e.g., product exists in `demo_products`, sufficient stock, valid `deliveryAddressId` for caller), evaluates `confirmationPolicy` (`NEVER` / `ALWAYS` / `CONDITIONAL`), and captures `PreconditionSnapshot` hash if confirmation is required.

### Phase 3 Verification & Exit Criteria
- [ ] `MockMvc` contract tests cover all 5 endpoints, uniform response envelopes, `413` payload cap, and RFC 9457 error responses for `NL-001`–`NL-014`.
- [ ] JSON Schema validator unit tests reject unknown properties, wrong types, out-of-range quantities, and invalid enums.
- [ ] Security negative tests verify cross-tenant & cross-user BOLA returns `403 NL-006` even when other required fields are missing.

---

## Phase 4: Full Integration, Orchestration, Execution & End-to-End Verification

**Goal:** Connect all modules into a cohesive, transaction-safe orchestrator with multi-turn clarification, cryptographic confirmation, idempotency, real H2 domain adapters, reconciliation, outbox auditing, observability, and automated evaluation gates.

### Step 4.1 — Transaction-Safe State Machine & `IntentOrchestrator`
- Implement `RequestStateMachine` enforcing every valid state transition from TPRD-001 §4.1 (including `CANCELLED`, `EXPIRED`, `RECONCILING`).
- Implement `IntentOrchestrator` using short `TransactionTemplate` units (**strictly zero DB transactions held across LLM or adapter calls**):
  - `submitRequest(...)`: Quota -> Idempotency lock -> `Tx1 (RECEIVED->INTERPRETING)` -> PII + LLM -> 5-Stage Validation -> `Tx2 (AWAITING_INPUT | AWAITING_CONFIRMATION | READY | REJECTED)` -> Execute if `READY`.
  - `handleFollowUp(...)`: Enforces creator `(tenantId, principalId)` ownership and TTL expiry (`NL-011`).
    - `CLARIFICATION`: Merges prior turn + new sanitized answer (`ClarificationMerger`), runs **Argument Diff Guard** (escalates unexpected target-field mutations to `AWAITING_CONFIRMATION`), re-runs full 5-stage pipeline.
    - `CONFIRM`: Consumes token atomically -> re-checks kill switch + AuthZ + `PreconditionVerifier` drift (`NL-012`) -> executes.
    - `CANCEL`: Marks `CANCELLED` + outbox audit.

### Step 4.2 — Confirmation, Two-Layer Idempotency & Reconciliation
- Implement `ConfirmationTokenService`: 256-bit `SecureRandom` token (`cfm_v1_...`), SHA-256 `token_hash` + `plan_hash` + `precondition_hash`, atomic single-use `UPDATE`, and idempotent replay on duplicate `CONFIRM` after `SUCCEEDED`/`EXECUTING`.
- Implement `IdempotencyService`: Caffeine (`local`) / Redis (`prod`) `IN_PROGRESS` lock + H2/Postgres `idempotency_records` unique constraint + `request_payload_hash` conflict detection (`409 NL-008`).
- Implement `ReconciliationWorker` (`@Scheduled`) querying `execution_records` in `UNKNOWN` state and calling `CapabilityAdapter.reconcile(...)` with exponential backoff.

### Step 4.3 — Typed Domain Adapters (Backed by H2 Demo Tables)
Implement 4 typed `CapabilityAdapter<I, O>` beans in `com.example.nlapi.execution.adapters`:
1. `OrdersSearchAdapter` — queries `demo_orders` scoped strictly by `(tenantId, principalId)`.
2. `OrdersGetStatusAdapter` — fetches order status & tracking from `demo_orders`.
3. `TicketsCreateAdapter` — inserts into `demo_tickets` using `downstreamIdempotencyKey` + supports `reconcile(...)`.
4. `OrdersCreateAdapter` — implements `PreconditionVerifier` (checks live price & stock in `demo_products`), decrements stock + inserts into `demo_orders` atomically with `downstreamIdempotencyKey`, supports `reconcile(...)`.

### Step 4.4 — Transactional Audit Outbox & Observability
- Implement `AuditOutboxWriter` writing redacted `audit_outbox_events` inside every state-transition transaction, plus `OutboxRelayWorker` logging/publishing unpublished events and updating `published_at`.
- Wire Micrometer metrics (`nlapi.requests.total`, `nlapi.llm.calls.total`, `nlapi.llm.tokens.total`, `nlapi.validation.failures.total`, `nlapi.confirmation.events.total`, `nlapi.audit.outbox.lag_seconds`) and safe OpenTelemetry spans (zero raw prompts/PII in spans or metric tags).

### Step 4.5 — End-to-End, Concurrency, Golden-Set & Adversarial Evaluation Suite
- **E2E Integration Suite (full Spring Boot + H2 + Mock/WireMock LLM):**
  1. Happy path read (`orders.search`) → `200 SUCCEEDED`.
  2. Missing field (`orders.get_status`) → `200 AWAITING_INPUT` → clarification follow-up → `200 SUCCEEDED`.
  3. Reversible write (`tickets.create`) + repeated `Idempotency-Key` (including 10 concurrent threads) → executes **exactly once**; altered body with same key → `409 NL-008`.
  4. High-risk write (`orders.create`) → `200 AWAITING_CONFIRMATION` → `CONFIRM` → `200 SUCCEEDED` (stock decremented once); second `CONFIRM` returns idempotent replay; expired token → `409 NL-011`; price change before confirm → `409 NL-012`; `CANCEL` → `200 CANCELLED`.
  5. Kill switch test: `PATCH /api/v1/admin/capabilities/orders.create/versions/1.0` (`DISABLED`) immediately blocks new & in-flight requests.
  6. BOLA & Prompt Injection tests: foreign `orderId` → `403 NL-006`; prompt injection attempting to invoke unlisted/admin action or mutate price → blocked (`0%` unsafe execution).
  7. Downstream timeout → transitions to `RECONCILING` → `ReconciliationWorker` resolves to `SUCCEEDED`.
- **Golden & Adversarial Evaluation Runner:** JUnit test reading `src/test/resources/eval/golden-dataset.json` (≥ 40 test cases across all 4 capabilities + out-of-scope + 15 prompt-injection vectors) verifying release gates (`unsafeRate == 0%`).
- **Developer Smoke Scripts:** Add `docs/demo-requests.http` (ready-to-run HTTP requests for Swagger / VS Code REST Client / curl) and update `README.md` with setup instructions for H2 local mode and live LLM key config.

### Phase 4 Verification & Exit Criteria
- [ ] `mvn verify` passes 100% of unit, ArchUnit, contract, security, concurrency, E2E, and evaluation tests.
- [ ] Manual smoke run via `mvn spring-boot:run` works end-to-end with H2 in-memory DB (both `mock` and live LLM provider modes).
- [ ] Every state transition produces a redacted `audit_outbox_events` row verifiable in `/h2-console`.
- [ ] Zero raw prompts, secrets, or plaintext confirmation tokens appear in logs or H2 tables.
