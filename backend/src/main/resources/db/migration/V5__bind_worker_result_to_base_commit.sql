-- 기존 대기 작업은 실제 Mac 작업자가 처음 확보할 때 기준 커밋이 정해진다.
ALTER TABLE workflow_job
    ADD COLUMN base_sha VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    MODIFY COLUMN result TEXT NULL;
