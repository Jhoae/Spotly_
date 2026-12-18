ALTER TABLE workflow_job
    ADD COLUMN attempt BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN worker_id VARCHAR(191) COLLATE utf8mb4_0900_bin NULL,
    ADD COLUMN lease_until DATETIME(6) NULL,
    ADD COLUMN result VARCHAR(2000) NULL,
    ADD INDEX ix_workflow_job_claim (status, lease_until, id);
