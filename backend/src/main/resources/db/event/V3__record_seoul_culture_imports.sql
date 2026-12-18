ALTER TABLE events
    ADD COLUMN district TEXT,
    ADD COLUMN venue TEXT,
    ADD COLUMN category TEXT,
    ADD COLUMN schedule_text TEXT,
    ADD COLUMN fee TEXT NOT NULL DEFAULT 'UNKNOWN' CHECK (fee IN ('UNKNOWN', 'PAID', 'FREE')),
    ADD COLUMN fee_text TEXT,
    ADD COLUMN latitude DOUBLE PRECISION CHECK (latitude BETWEEN -90 AND 90),
    ADD COLUMN longitude DOUBLE PRECISION CHECK (longitude BETWEEN -180 AND 180),
    ADD CONSTRAINT event_coordinate_pair CHECK ((latitude IS NULL) = (longitude IS NULL));

ALTER TABLE event_sources ADD COLUMN last_seen_at TIMESTAMPTZ;

CREATE TABLE event_import_runs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    provider TEXT NOT NULL,
    first_index INTEGER NOT NULL CHECK (first_index > 0),
    last_index INTEGER NOT NULL CHECK (last_index >= first_index),
    started_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    finished_at TIMESTAMPTZ,
    status TEXT NOT NULL DEFAULT 'RUNNING' CHECK (status IN ('RUNNING','SUCCEEDED','PARTIAL','FAILED')),
    next_index INTEGER NOT NULL,
    retry_from INTEGER,
    failure_index INTEGER,
    failure_reason TEXT
);

CREATE TABLE event_import_items (
    run_id BIGINT NOT NULL REFERENCES event_import_runs(id),
    row_index INTEGER NOT NULL,
    source_key TEXT,
    event_id BIGINT,
    outcome TEXT NOT NULL CHECK (outcome IN ('INSERTED','UPDATED','UNCHANGED','REJECTED')),
    reason TEXT,
    before_data JSONB,
    after_data JSONB,
    PRIMARY KEY (run_id, row_index)
);
