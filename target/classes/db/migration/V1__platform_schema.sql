-- Platform Schema (H2 PostgreSQL-mode & PostgreSQL 16 portable)

CREATE TABLE capability_versions (
    capability_id        VARCHAR(120) NOT NULL,
    version              VARCHAR(20)  NOT NULL,
    domain               VARCHAR(64)  NOT NULL,
    owner_email          VARCHAR(255) NOT NULL,
    risk_level           VARCHAR(16)  NOT NULL CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH')),
    execution_mode       VARCHAR(16)  NOT NULL CHECK (execution_mode IN ('SYNC', 'ASYNC')),
    runtime_status       VARCHAR(16)  NOT NULL CHECK (runtime_status IN ('DRAFT', 'ACTIVE', 'DEPRECATED', 'DISABLED')),
    adapter_key          VARCHAR(120) NOT NULL,
    descriptor_json      TEXT         NOT NULL,
    input_schema_json    TEXT         NOT NULL,
    schema_checksum      VARCHAR(64)     NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by           VARCHAR(128) NOT NULL,
    PRIMARY KEY (capability_id, version)
);
CREATE INDEX idx_cap_runtime_status ON capability_versions (runtime_status, domain);

CREATE TABLE nl_requests (
    request_id           VARCHAR(36)  PRIMARY KEY,
    tenant_id            VARCHAR(64)  NOT NULL,
    principal_id         VARCHAR(128) NOT NULL,
    correlation_id       VARCHAR(64)  NOT NULL,
    locale               VARCHAR(16)  NOT NULL DEFAULT 'en-US',
    status               VARCHAR(32)  NOT NULL CHECK (status IN (
                            'RECEIVED','INTERPRETING','VALIDATING','AWAITING_INPUT',
                            'AWAITING_CONFIRMATION','READY','EXECUTING','RECONCILING',
                            'SUCCEEDED','FAILED','REJECTED','CANCELLED','EXPIRED'
                         )),
    capability_id        VARCHAR(120),
    capability_version   VARCHAR(20),
    intent_sha256        VARCHAR(64)     NOT NULL,
    turn_count           SMALLINT     NOT NULL DEFAULT 0,
    max_turns            SMALLINT     NOT NULL DEFAULT 3,
    expires_at           TIMESTAMP WITH TIME ZONE,
    error_code           VARCHAR(32),
    response_envelope    TEXT,
    version              BIGINT       NOT NULL DEFAULT 0,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_nl_req_tenant_principal ON nl_requests (tenant_id, principal_id, created_at);
CREATE INDEX idx_nl_req_correlation ON nl_requests (correlation_id);
CREATE INDEX idx_nl_req_status ON nl_requests (status, updated_at);

CREATE TABLE idempotency_records (
    tenant_id            VARCHAR(64)  NOT NULL,
    idempotency_key_hash VARCHAR(64)     NOT NULL,
    request_payload_hash VARCHAR(64)     NOT NULL,
    request_id           VARCHAR(36)  NOT NULL REFERENCES nl_requests(request_id),
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (tenant_id, idempotency_key_hash)
);
CREATE INDEX idx_idem_expires ON idempotency_records (expires_at);

CREATE TABLE interpretation_turns (
    turn_id              VARCHAR(36)  PRIMARY KEY,
    request_id           VARCHAR(36)  NOT NULL REFERENCES nl_requests(request_id),
    turn_number          SMALLINT     NOT NULL,
    model_id             VARCHAR(100) NOT NULL,
    provider_id          VARCHAR(64)  NOT NULL,
    prompt_version       VARCHAR(64)  NOT NULL,
    prompt_checksum      VARCHAR(64)     NOT NULL,
    capability_id        VARCHAR(120),
    capability_version   VARCHAR(20),
    sanitized_arguments  TEXT,
    missing_fields       TEXT         NOT NULL DEFAULT '[]',
    ambiguities          TEXT         NOT NULL DEFAULT '[]',
    confidence           NUMERIC(4,3),
    prompt_tokens        INT          NOT NULL,
    completion_tokens    INT          NOT NULL,
    llm_latency_ms       INT          NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_interp_req_turn UNIQUE (request_id, turn_number)
);

CREATE TABLE confirmation_records (
    confirmation_id      VARCHAR(36)  PRIMARY KEY,
    request_id           VARCHAR(36)  NOT NULL REFERENCES nl_requests(request_id),
    tenant_id            VARCHAR(64)  NOT NULL,
    principal_id         VARCHAR(128) NOT NULL,
    token_hash           VARCHAR(64)     NOT NULL UNIQUE,
    plan_hash            VARCHAR(64)     NOT NULL,
    precondition_hash    VARCHAR(64),
    precondition_meta    TEXT,
    expires_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at          TIMESTAMP WITH TIME ZONE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_conf_req ON confirmation_records (request_id);

CREATE TABLE execution_records (
    execution_id               VARCHAR(36)  PRIMARY KEY,
    request_id                 VARCHAR(36)  NOT NULL UNIQUE REFERENCES nl_requests(request_id),
    tenant_id                  VARCHAR(64)  NOT NULL,
    adapter_key                VARCHAR(120) NOT NULL,
    downstream_idempotency_key VARCHAR(64)     NOT NULL UNIQUE,
    downstream_reference       VARCHAR(255),
    outcome                    VARCHAR(32)  NOT NULL CHECK (outcome IN ('IN_PROGRESS','SUCCEEDED','FAILED','UNKNOWN','MANUAL_REVIEW')),
    reconcile_attempts         SMALLINT     NOT NULL DEFAULT 0,
    next_reconcile_at          TIMESTAMP WITH TIME ZONE,
    downstream_latency_ms      INT,
    error_detail_code          VARCHAR(64),
    started_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at               TIMESTAMP WITH TIME ZONE
);
CREATE INDEX idx_exec_reconcile ON execution_records (outcome, next_reconcile_at);

CREATE TABLE audit_outbox_events (
    event_id             VARCHAR(36)  PRIMARY KEY,
    request_id           VARCHAR(36)  NOT NULL,
    tenant_id            VARCHAR(64)  NOT NULL,
    principal_id         VARCHAR(128) NOT NULL,
    event_type           VARCHAR(64)  NOT NULL,
    decision_code        VARCHAR(64)  NOT NULL,
    redacted_payload     TEXT         NOT NULL,
    published_at         TIMESTAMP WITH TIME ZONE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_audit_unpublished ON audit_outbox_events (published_at, created_at);
CREATE INDEX idx_audit_request ON audit_outbox_events (request_id, created_at);

CREATE TABLE model_evaluations (
    evaluation_id        VARCHAR(36)  PRIMARY KEY,
    dataset_version      VARCHAR(64)  NOT NULL,
    capability_id        VARCHAR(120) NOT NULL,
    model_id             VARCHAR(100) NOT NULL,
    prompt_version       VARCHAR(64)  NOT NULL,
    metrics_json         TEXT         NOT NULL,
    passed_gate          BOOLEAN      NOT NULL,
    run_at               TIMESTAMP WITH TIME ZONE NOT NULL
);
