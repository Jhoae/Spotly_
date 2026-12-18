-- 신규 MySQL 설치는 승인·작업·CI 스키마에서 시작한다. 기존 설치는 V1–V4 이력을 유지한다.
CREATE TABLE workflow_issue (
    issue_key VARCHAR(100) PRIMARY KEY,
    revision BIGINT NOT NULL DEFAULT 0
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE workflow_delivery (
    delivery_id VARCHAR(191) PRIMARY KEY,
    issue_key VARCHAR(100) NOT NULL,
    input_version BIGINT NOT NULL,
    revision BIGINT NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (issue_key) REFERENCES workflow_issue(issue_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE workflow_job (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    issue_key VARCHAR(100) NOT NULL,
    approval_revision BIGINT NOT NULL,
    input_version BIGINT NOT NULL,
    approved_by VARCHAR(191) NOT NULL,
    status VARCHAR(16) NOT NULL,
    attempt BIGINT NOT NULL DEFAULT 0,
    worker_id VARCHAR(191) COLLATE utf8mb4_0900_bin NULL,
    lease_until DATETIME(6) NULL,
    result VARCHAR(2000) NULL,
    INDEX ix_workflow_job_claim (status, lease_until, id),
    UNIQUE KEY uq_job_approval (issue_key, approval_revision),
    FOREIGN KEY (issue_key) REFERENCES workflow_issue(issue_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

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
