-- 이전 버전의 RUNNING에는 생존을 판정할 세션 잠금이 없다.
ALTER TABLE event_import_runs
    ADD COLUMN session_managed BOOLEAN NOT NULL DEFAULT false,
    DROP CONSTRAINT event_import_runs_status_check,
    ADD CONSTRAINT event_import_runs_status_check
        CHECK (status IN ('RUNNING','SUCCEEDED','PARTIAL','FAILED','INTERRUPTED'));
