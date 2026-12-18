ALTER TABLE workflow_ci_round DROP CHECK workflow_ci_round_chk_1,
    ADD CONSTRAINT ck_ci_round_budget CHECK (round_no BETWEEN 1 AND 4);
ALTER TABLE workflow_pr_round DROP CHECK workflow_pr_round_chk_1,
    ADD CONSTRAINT ck_pr_round_budget CHECK (round_no BETWEEN 1 AND 4);

ALTER TABLE workflow_pr_review
    DROP PRIMARY KEY,
    MODIFY review_id BIGINT NULL,
    ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    ADD COLUMN ci_run_id BIGINT NULL,
    ADD UNIQUE KEY uq_rework_review (review_id),
    ADD UNIQUE KEY uq_rework_ci (ci_run_id),
    ADD CONSTRAINT ck_rework_source CHECK ((review_id IS NULL) <> (ci_run_id IS NULL));
