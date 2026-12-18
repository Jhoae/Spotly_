ALTER TABLE event_import_runs
    ADD COLUMN retry_of_run_id bigint REFERENCES event_import_runs(id);
