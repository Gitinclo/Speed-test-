-- PulseNet Cloud Control Plane — PostgreSQL 16 Initial Relational Schema
-- Apply idempotently via `psql "$DATABASE_URL" -f cloud/control-plane/sql/001_initial_pulsenet_sql.sql`

CREATE TABLE IF NOT EXISTS cp_device_keys (
    key_id TEXT PRIMARY KEY,
    key_base64 TEXT NOT NULL,
    updated_at_millis BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS cp_replay_nonces (
    nonce_key TEXT PRIMARY KEY,
    expires_at_millis BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_cp_replay_nonces_expires
    ON cp_replay_nonces (expires_at_millis);

CREATE TABLE IF NOT EXISTS cp_telemetry_records (
    device_key_id TEXT NOT NULL,
    record_timestamp_millis BIGINT NOT NULL,
    download_mbps DOUBLE PRECISION NOT NULL,
    upload_mbps DOUBLE PRECISION NOT NULL,
    ping_ms DOUBLE PRECISION NOT NULL,
    jitter_ms DOUBLE PRECISION NOT NULL,
    loaded_download_ping_ms DOUBLE PRECISION NOT NULL DEFAULT 0,
    loaded_upload_ping_ms DOUBLE PRECISION NOT NULL DEFAULT 0,
    bufferbloat_grade TEXT NOT NULL DEFAULT 'UNKNOWN',
    network_type TEXT NOT NULL DEFAULT 'UNKNOWN',
    redacted_network_label TEXT NOT NULL DEFAULT 'Redacted',
    server_region TEXT NOT NULL DEFAULT 'AUTO',
    data_used_mb DOUBLE PRECISION NOT NULL DEFAULT 0,
    is_background BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (device_key_id, record_timestamp_millis)
);

CREATE INDEX IF NOT EXISTS idx_cp_telemetry_device_ts
    ON cp_telemetry_records (device_key_id, record_timestamp_millis ASC);

CREATE TABLE IF NOT EXISTS cp_rtdn_events (
    message_id TEXT PRIMARY KEY,
    purchase_token_hash TEXT NOT NULL,
    notification_type INTEGER NOT NULL,
    subscription_id TEXT NOT NULL,
    event_time_millis BIGINT NOT NULL,
    processed_at_millis BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS cp_entitlements (
    purchase_token_hash TEXT PRIMARY KEY,
    authoritative_tier TEXT NOT NULL,
    authoritative_status TEXT NOT NULL,
    expires_at_millis BIGINT,
    event_time_millis BIGINT NOT NULL,
    last_message_id TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS cp_decision_evaluations (
    device_key_id TEXT NOT NULL,
    record_timestamp_millis BIGINT NOT NULL,
    overall_score INTEGER NOT NULL CHECK (overall_score >= 0 AND overall_score <= 100),
    tier_grade TEXT NOT NULL,
    category TEXT NOT NULL,
    gaming_ready BOOLEAN NOT NULL,
    video_call_ready BOOLEAN NOT NULL,
    streaming_4k_ready BOOLEAN NOT NULL,
    sla_dispute_recommended BOOLEAN NOT NULL,
    confidence_percent INTEGER NOT NULL CHECK (confidence_percent >= 0 AND confidence_percent <= 100),
    summary_reason TEXT NOT NULL,
    recommended_action TEXT NOT NULL,
    evaluation_source TEXT NOT NULL,
    model_used TEXT NOT NULL,
    evaluated_at_millis BIGINT NOT NULL,
    PRIMARY KEY (device_key_id, record_timestamp_millis)
);

CREATE INDEX IF NOT EXISTS idx_cp_decisions_device_score
    ON cp_decision_evaluations (device_key_id, overall_score DESC, evaluated_at_millis DESC);

CREATE INDEX IF NOT EXISTS idx_cp_decisions_device_sla
    ON cp_decision_evaluations (device_key_id, sla_dispute_recommended, evaluated_at_millis DESC);
