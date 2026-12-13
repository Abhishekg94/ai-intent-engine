# PRD-001 Critical Analysis & Technical Readiness Assessment

**Source Document:** Natural Language POST API Platform — Product Requirements Document (`PRD-001`, Version 1.0, 12 Dec 2026)  
**Target Output:** Technical Product Requirements Document ([TECHNICAL_PRD.md](file:///c:/Users/abhis/workspace/ai-pro/docs/TECHNICAL_PRD.md))  
**Assessment Scope:** Architecture, API Contracts, AI/LLM Pipeline, State & Concurrency, Data Persistence, Security, Resilience, and Operability.

---

## 1. Executive Assessment

PRD-001 is an unusually well-scoped product baseline for an enterprise LLM platform. Its **core architectural invariant**—treating the LLM strictly as an untrusted natural-language-to-structured-plan translator while keeping authorization, validation, confirmation, and execution inside deterministic application code—is sound and avoids the major failure modes of unconstrained agentic designs.

However, as a product document, PRD-001 leaves **several internal contract contradictions, concurrency/transaction traps, security edge cases, and unresolved architectural decisions** that would cause rework or production incidents if engineering began coding directly from it.

### Readiness Scorecard

| Dimension | PRD-001 Score | Summary |
|---|---|---|
| Product Scope & Framing | **9 / 10** | Clear non-goals, bounded MVP (3–5 capabilities), strong phased rollout. |
| API Contract Precision | **5 / 10** | Status enum drift (`NEEDS_INPUT` vs `AWAITING_INPUT`), inconsistent response envelopes, missing `GET` endpoint, ambiguous `200` vs `422` rules. |
| State Machine & Workflow | **5 / 10** | Missing `CANCELLED`, `EXPIRED`, and `RECONCILING` states; no multi-turn cap or argument-merge rules. |
| AI / LLM Pipeline | **6 / 10** | Good structured-output & golden-set principles, but lacks prompt-injection framing, PII-vs-extraction mechanics, repair retry rules, and catalog scaling design. |
| Concurrency & Persistence | **4 / 10** | No transaction-vs-LLM-I/O boundary, missing Java 21 virtual-thread/bulkhead design, incomplete idempotency race handling, no DDL or Redis keyspace. |
| Security & Privacy | **7 / 10** | Strong threat model and principle of least privilege, but has a BOLA/IDOR oracle gap during clarification and TOCTOU drift during confirmation. |
| Observability & Testing | **7 / 10** | Good test layers and span concepts, but lacks concrete metric names, cardinality guardrails, and CI evaluation gates. |
| Operational Readiness | **6 / 10** | Mentions kill switches and runbooks, but omits cache invalidation, outbox durability, and downstream reconciliation mechanics. |

---

## 2. Architectural Strengths to Preserve

1. **Deterministic Control Plane:** The LLM never holds authorization authority, never discovers arbitrary external APIs, and never generates executable code or SQL.
2. **Allowlisted Capability Catalog:** Operations are strictly versioned, owned, risk-classified, and mapped to typed Spring-managed adapters.
3. **Fail-Closed Default:** Unknown intents, schema violations, provider outages, and low-confidence interpretations refuse execution rather than guessing.
4. **Coexistence Strategy:** Existing REST/domain APIs remain the source of truth; the NL platform is an additive orchestration layer that can be disabled via kill switch without impacting core services.
5. **Measurable Quality Discipline:** Versioned golden datasets, offline regression comparisons, and zero-tolerance unsafe-execution gates.

---

## 3. Internal Contradictions & Spec Inconsistencies Found in PRD-001

| # | PRD-001 Reference | Inconsistency / Conflict | Production Impact | Resolution in TPRD-001 |
|---|---|---|---|---|
| **C-1** | §7.2 vs §9.4 & §20 | State model defines `AWAITING_INPUT`, while §9.4 response example and §20 AC #3 use `NEEDS_INPUT`. | Broken client parsers, enum mismatch between DB and REST API. | Standardize on **`AWAITING_INPUT`** across DB, domain model, events, and REST contract (single source of truth). |
| **C-2** | §9.3 vs §9.4 vs §9.5 | Response envelopes are inconsistent: §9.3 includes `capabilityVersion`, `result`, `correlationId`; §9.4 drops `capabilityVersion`; §9.5 drops `capabilityVersion`, `result`, and `correlationId`. | Fragile OpenAPI codegen and inconsistent SDK models. | Enforce a single strict `NlRequestResponse` schema with required top-level fields (`requestId`, `status`, `intent`, `result`, `nextAction`, `correlationId`, `timestamp`). |
| **C-3** | §9.7 vs §15 | §9.7 allows `422` for "ambiguous" requests, while §7.3 & §9.4 return `200` with `CLARIFICATION` for ambiguous requests (`NL-002`). | Clients cannot reliably branch between interactive workflows and terminal errors. | Separate cleanly: **recoverable interactive turns** (`AWAITING_INPUT`, `AWAITING_CONFIRMATION`) always return **`200 OK`** with `nextAction`; **terminal semantic failures** (`NL-001`, `NL-005`, `NL-013`) return **`422 Unprocessable Content`** with RFC 9457 `ProblemDetail`. |
| **C-4** | §7.2 vs §9.6, §15, §17.1 | State model omits `CANCELLED` (needed by §9.6 `CANCEL`), `EXPIRED` (needed by `NL-011` and confirmation TTL), and `RECONCILING` (needed by §15 uncertain downstream mutations). | Illegal state transitions or overloaded `FAILED` status causing incorrect retries and broken audit analytics. | Expand canonical state machine to include `CANCELLED`, `EXPIRED`, and `RECONCILING` with explicit transition guards. |
| **C-5** | §9.7 vs §9.1–9.6 | §9.7 lists `202 Accepted` (async processing) and `404 Unknown request resource`, yet no `GET /api/v1/nl/requests/{requestId}` endpoint is defined. | Clients have no way to poll async executions or retrieve request outcomes after network disconnects. | Add `GET /api/v1/nl/requests/{requestId}` (caller- and tenant-scoped) plus optional `GET /api/v1/nl/capabilities`. |
| **C-6** | §9.2 vs §9.6 | §9.2 accepts `context.conversationId` & `context.priorRequestId` on `POST /requests`, while §9.6 defines `POST /requests/{requestId}/responses` for follow-ups. | Ambiguous client routing and risk of duplicate execution if a clarification answer is sent to `POST /requests`. | Reserve `POST /requests/{requestId}/responses` exclusively for active clarification/confirmation/cancellation of an open request. Treat `context.conversationId` strictly as correlation metadata in MVP (non-authoritative). |

---

## 4. Deep-Dive: Critical Engineering & Security Gaps

### Gap 1: DB Connection Pool Exhaustion During LLM Calls
PRD-001 specifies Spring Boot + PostgreSQL + synchronous LLM calls, without defining transaction boundaries or thread management.
- **Risk:** If `@Transactional` wraps the orchestrator method calling the LLM (1–8s latency), HikariCP connections (typically 10–30 per pod) exhaust immediately under light traffic, taking down the service. Similarly, Tomcat's default platform thread pool (~200 threads) saturates during provider slowdowns.
- **TPRD-001 Fix:**
  - Enable **Java 21 Virtual Threads** (`spring.threads.virtual.enabled=true`) paired with bounded Resilience4j `Bulkhead` semaphores per LLM provider and downstream service.
  - Enforce **short, atomic DB transactions** only for state persistence (`persistReceived`, `persistInterpretation`, `markExecuting`, `persistOutcome`). **Never hold a DB transaction or JDBC connection across HTTP calls.**

### Gap 2: BOLA / IDOR Information Oracle During Clarification & Validation
PRD-001 §11.5 runs capability filtering pre-LLM, then checks resource authorization in Step 6, and asks for clarification in Step 7.
- **Risk:** If a caller asks *"Cancel order ORD-9999"* (belonging to another customer/tenant) and a required field (e.g., `reason`) is missing, returning `AWAITING_INPUT: "What is your cancellation reason for order ORD-9999?"` confirms the foreign order exists. Similarly, returning dynamic validation errors for unowned resources leaks state.
- **TPRD-001 Fix:** Execute **Resource-Level Authorization** on every extracted resource identifier *before* generating clarification prompts, validation details, or confirmation summaries. On unauthorized resource access, immediately transition to `REJECTED` (`403 Forbidden`, `NL-006`) without revealing resource existence.

### Gap 3: Idempotency Race Conditions & Confirmation Retry Semantics
PRD-001 mentions idempotency keys and single-use confirmation tokens, but omits concurrent retry and network-timeout edge cases:
- **Race A (Concurrent identical requests):** Two requests with the same `Idempotency-Key` arrive 20ms apart. Without an atomic lock, both invoke the LLM and downstream service.
- **Race B (Key reuse with altered intent):** Client accidentally reuses an `Idempotency-Key` with a different `intent`. Returning the old response silently causes silent business bugs.
- **Race C (Timeout during `CONFIRM`):** Client calls `POST /requests/{id}/responses` with `CONFIRM`. Downstream succeeds, but the response drops before reaching the client. Client retries `CONFIRM` with the same token — naive single-use token rejection tells the client the token is invalid, leaving them unsure if the transfer happened.
- **TPRD-001 Fix:**
  - Store `request_payload_hash = SHA-256(canonical(intent, locale, context))` alongside `idempotency_key_hash`. Same key + different hash → `409 NL-008 IDEMPOTENCY_CONFLICT`.
  - Use a Redis atomic lock (`SET NX PX`) + PostgreSQL unique constraint for `IN_PROGRESS` requests; concurrent duplicate returns `409` with `Retry-After: 2`.
  - Bind confirmation consumption atomically (`UPDATE confirmation_records SET consumed_at = NOW() WHERE ... AND consumed_at IS NULL`), and if the exact same `(principalId, requestId, tokenHash)` retries after `SUCCEEDED`/`EXECUTING`, return the recorded/current state idempotently (`Idempotency-Replayed: true`) instead of a misleading invalid-token error.

### Gap 4: Confirmation TOCTOU (Time-of-Check to Time-of-Use) Drift
Between issuing `AWAITING_CONFIRMATION` and the user clicking Confirm (up to 5 minutes later):
- Prices, inventory, exchange rates, beneficiary details, or caller roles can change.
- **TPRD-001 Fix:** Confirmation tokens bind a cryptographic hash of `(capabilityId, capabilityVersion, canonicalNormalizedArgs, principalId, tenantId, preconditionSnapshotHash)`. Domain adapters for high-risk capabilities implement an optional `PreconditionVerifier` hook to re-verify state (e.g., price/version ETag) before execution; drift returns `409 NL-012 STATE_CHANGED` and requires a fresh plan.

### Gap 5: PII Redaction vs Parameter Extraction Tension
PRD-001 §10.4 & §13.1 require redacting PII before sending text to external LLMs, yet realistic intents contain emails, phone numbers, names, or order references that *must* be extracted into typed parameters.
- **TPRD-001 Fix:** Implement a two-tier `PiiSanitizer`:
  1. **Hard-Drop / Reject Class (Never Sent, Never Detokenized):** Credit card PANs, CVVs, passwords, bearer tokens, API keys, raw government IDs (unless explicitly allowlisted on a private-VPC model).
  2. **Reversible Pseudonymization Class (Tokenized Per Request):** Emails, phone numbers, postal codes, customer account numbers are replaced with deterministic request-scoped placeholders (`{{EMAIL_1}}`, `{{PHONE_1}}`) before LLM transmission, kept in ephemeral encrypted memory/Redis (TTL = request lifecycle), and **detokenized only inside the deterministic validation boundary** before domain execution.

### Gap 6: Multi-Turn Clarification Merging & Infinite-Loop Abuse
PRD-001 does not specify how follow-up clarification text merges with prior extracted fields or how many turns are permitted.
- **Risk:** Attackers or confused users can burn LLM tokens indefinitely in an open clarification loop, or a clarification turn can use prompt injection to alter an already-extracted target (`productId`, `amount`, `customerId`).
- **TPRD-001 Fix:**
  - Hard cap **`maxClarificationTurns = 3`** and request TTL (**15 minutes**); exceeding either transitions to `REJECTED` (`422 NL-013`) or `EXPIRED` (`410 / 409 NL-011`).
  - Pass prior validated arguments as immutable context during clarification merge, compute a deterministic **argument diff**, and force re-validation + re-authorization of the full merged plan (and escalate to confirmation if a previously non-missing sensitive field was mutated).

### Gap 7: Capability Catalog Prompt Scaling
Injecting full JSON Schemas and examples for all capabilities into a single prompt works up to ~15–20 capabilities, after which prompt size, latency, token cost, and tool-confusion errors rise sharply.
- **TPRD-001 Fix:** Support a clean `CapabilitySelector` strategy interface:
  - **MVP (`DirectCatalogSelector`):** Filters published capabilities by `(tenantId, principalScopes)` and sends compact schemas directly (optimal for ≤ 20 capabilities).
  - **Phase 2 (`HybridRetrievalSelector`):** Two-stage retrieval using BM25 + vector embeddings (`pgvector`) scoped by permissions (top-K = 6 candidates) before structured extraction.

### Gap 8: Audit Durability vs Latency
Writing audit events synchronously over HTTP/Kafka or relying on Redis violates either latency SLOs or tamper-resistant durability.
- **TPRD-001 Fix:** Use the **Transactional Outbox Pattern** (`audit_outbox_events` table committed in the same PostgreSQL transaction as the state transition), with an asynchronous relay publishing to SIEM / Kafka / WORM storage. Guarantees zero lost audit records even if the process crashes right after downstream execution.

### Gap 9: Downstream Uncertainty & Reconciliation
PRD-001 §15 rightly warns against blindly retrying non-idempotent downstream mutations on timeout, but provides no technical mechanism.
- **TPRD-001 Fix:** Introduce the `RECONCILING` state and require every mutating `CapabilityAdapter` to derive a deterministic `downstreamIdempotencyKey = HMAC-SHA256(tenantId + requestId + capabilityId)` passed to the downstream service, plus implement a `reconcile(downstreamIdempotencyKey)` query method invoked by a scheduled reconciliation worker (exponential backoff, dead-letter alert after max attempts).

### Gap 10: Observability Cardinality & Telemetry Leakage
PRD-001 warns against PII in traces/metrics, but developers frequently attach Spring AI default tags or full HTTP bodies to OpenTelemetry spans.
- **TPRD-001 Fix:** Explicitly disable raw prompt/completion span capture in production configuration, define a strict **telemetry attribute allowlist**, and forbid high-cardinality labels (`requestId`, `principalId`, `correlationId`) in Micrometer metrics (keep them in traces and structured logs only).

---

## 5. Resolution of PRD-001 Open Questions & Recommended ADRs

PRD-001 §22 lists 9 open questions and 6 required ADRs. To unblock technical design, TPRD-001 establishes **opinionated, reversible MVP defaults** for each:

| PRD-001 Open Question | ADR | Recommended MVP Default in TPRD-001 | Trigger to Revisit |
|---|---|---|---|
| Initial business domain | — | **Enterprise Order & Fulfillment Management** (or Internal IT Access Requests) with 4 bounded capabilities: 2 read-only, 1 low-risk reversible write, 1 confirmation-gated write. | Stakeholder sign-off in Phase 0. |
| LLM provider & deployment | **ADR-001** | Custom internal `LlmProvider` SPI backed by **Spring AI** (or thin HTTP client adapter) targeting an enterprise-approved private/zero-retention endpoint (e.g., Vertex AI Gemini / Azure OpenAI) with strict JSON Schema structured output. | Data residency change, multi-provider failover, or cost optimization. |
| Capability registry source of truth | **ADR-002** | **Git-versioned declarative YAML/JSON specs** synced into PostgreSQL on deploy (read-only runtime catalog + DB-backed runtime `status`/`killSwitch` override table). | Self-service UI catalog authoring by domain teams (Phase 4). |
| Clarification & confirmation state | **ADR-003** | **Server-side persisted state in PostgreSQL** (authoritative) + **Redis cache/locks** (ephemeral acceleration). Never trust client-supplied plan state. | Never revert to client-trusted state; scale via DB partitioning. |
| Sync vs Async execution | **ADR-004** | **Synchronous-first HTTP** for MVP (`timeout <= 15s`), with `executionMode: ASYNC` hook returning `202 Accepted` + `GET /requests/{id}` polling ready for long-running Phase 2+ capabilities. | Any capability with p95 downstream latency > 8s. |
| Audit, retention & raw prompt policy | **ADR-005** | **Do not persist raw user intents or raw LLM outputs by default** in production. Persist redacted/hashed `InterpretationTurn` records + transactional outbox `AuditEvent`s (90-day hot DB, 1–7 yr archived WORM per domain policy). Optional opt-in encrypted debug capture for non-prod/pilot only. | Legal/regulatory mandate requiring verbatim capture with legal hold. |
| Idempotency & reconciliation | **ADR-006** | **Two-layer idempotency** (Redis `IN_PROGRESS` lock + Postgres `UNIQUE` record + payload hash) + deterministic `downstreamIdempotencyKey` + `RECONCILING` background worker. | High-throughput event-driven saga orchestration (Kafka/Temporal). |
| Confirmation UX | ADR-003 | Explicit `POST /api/v1/nl/requests/{id}/responses` with `responseType: CONFIRM | CANCEL` + opaque single-use `confirmationToken` (5 min TTL). | Step-up MFA / out-of-band approval workflows (Phase 3+). |
| Performance SLOs | — | Provisional benchmark targets: Availability `99.9%`, non-LLM platform overhead p95 `<= 250ms`, end-to-end p95 `<= 3.5s` (excluding slow downstream), Schema validity `>= 99.5%`. Re-baseline after Phase 2 pilot. | Completion of Phase 2 load & model benchmark. |
