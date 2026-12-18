ALTER TABLE workflow_pr_review ADD COLUMN next_base_sha CHAR(40) NULL,
    ADD CONSTRAINT ck_rework_next_base CHECK (next_base_sha IS NULL OR ci_run_id IS NOT NULL);
