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
    UNIQUE KEY uq_job_approval (issue_key, approval_revision),
    FOREIGN KEY (issue_key) REFERENCES workflow_issue(issue_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
