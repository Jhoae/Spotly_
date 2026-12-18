CREATE TABLE workflow_pr_review (
    review_id BIGINT NOT NULL PRIMARY KEY,
    job_id BIGINT NOT NULL,
    pr_number INT NOT NULL,
    reviewed_sha CHAR(40) NOT NULL,
    feedback_sha256 CHAR(64) NOT NULL,
    candidate_sha CHAR(40),
    state VARCHAR(16) NOT NULL,
    INDEX ix_review_job (job_id, review_id),
    FOREIGN KEY (job_id) REFERENCES workflow_job(id),
    CHECK (state IN ('RECEIVED','PREPARED','PUBLISHED','NEEDS_HUMAN'))
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
