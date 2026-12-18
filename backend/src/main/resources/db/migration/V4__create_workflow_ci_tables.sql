CREATE TABLE workflow_ci_round (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    job_id BIGINT NOT NULL,
    round_no INT NOT NULL,
    pr_number INT NOT NULL,
    sha VARCHAR(40) NOT NULL,
    workflow VARCHAR(100) NOT NULL,
    run_id VARCHAR(191) NOT NULL,
    run_attempt INT NOT NULL,
    phase VARCHAR(20) NOT NULL,
    CHECK (round_no IN (1, 2)),
    CHECK (phase IN ('RESERVED', 'STARTED', 'PASSED', 'FAILED', 'CANCELLED', 'INFRA_FAILED')),
    UNIQUE KEY uq_ci_slot (job_id, round_no),
    UNIQUE KEY uq_ci_run (run_id, run_attempt),
    FOREIGN KEY (job_id) REFERENCES workflow_job(id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE workflow_ci_event (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    job_id BIGINT NOT NULL,
    delivery_id VARCHAR(191) NOT NULL,
    pr_number INT NOT NULL,
    sha VARCHAR(40) NOT NULL,
    workflow VARCHAR(100) NOT NULL,
    run_id VARCHAR(191) NOT NULL,
    run_attempt INT NOT NULL,
    kind VARCHAR(24) NOT NULL,
    disposition VARCHAR(24) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_ci_delivery (job_id, delivery_id),
    FOREIGN KEY (job_id) REFERENCES workflow_job(id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;
