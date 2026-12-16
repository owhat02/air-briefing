CREATE TABLE snapshots (
    id BIGSERIAL PRIMARY KEY,
    collected_at TIMESTAMPTZ NOT NULL,
    total_rows INTEGER NOT NULL CHECK (total_rows >= 0),
    accepted_rows INTEGER NOT NULL CHECK (accepted_rows >= 0),
    rejected_rows INTEGER NOT NULL CHECK (rejected_rows >= 0),
    reject_rate NUMERIC(5, 4) NOT NULL CHECK (reject_rate >= 0 AND reject_rate <= 1),
    source VARCHAR(128) NOT NULL,
    raw_result_code VARCHAR(64),
    CONSTRAINT snapshots_row_counts_match CHECK (accepted_rows + rejected_rows = total_rows)
);

CREATE INDEX idx_snapshots_collected_at ON snapshots (collected_at DESC);

CREATE TABLE snapshot_rows (
    id BIGSERIAL PRIMARY KEY,
    snapshot_id BIGINT NOT NULL REFERENCES snapshots (id) ON DELETE CASCADE,
    district_name VARCHAR(80) NOT NULL,
    measured_at_raw VARCHAR(64) NOT NULL,
    grade VARCHAR(32) NOT NULL,
    index_value NUMERIC(10, 2) NOT NULL,
    pm10 NUMERIC(10, 2),
    pm25 NUMERIC(10, 2),
    o3 NUMERIC(10, 3),
    no2 NUMERIC(10, 3),
    co NUMERIC(10, 3),
    so2 NUMERIC(10, 3),
    pollutant VARCHAR(32),
    CONSTRAINT snapshot_rows_one_district UNIQUE (snapshot_id, district_name)
);

CREATE TABLE report_jobs (
    id UUID PRIMARY KEY,
    snapshot_id BIGINT NOT NULL REFERENCES snapshots (id) ON DELETE CASCADE,
    status VARCHAR(16) NOT NULL CHECK (status IN ('queued', 'running', 'done', 'failed')),
    reason_code VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX uq_report_jobs_one_active_per_snapshot
    ON report_jobs (snapshot_id)
    WHERE status IN ('queued', 'running');
CREATE INDEX idx_report_jobs_status_created_at ON report_jobs (status, created_at);
CREATE INDEX idx_report_jobs_snapshot_id ON report_jobs (snapshot_id);

CREATE TABLE reports (
    id BIGSERIAL PRIMARY KEY,
    job_id UUID NOT NULL UNIQUE REFERENCES report_jobs (id) ON DELETE CASCADE,
    payload JSONB NOT NULL
);
