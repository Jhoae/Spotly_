ALTER TABLE event_sources
    ADD COLUMN checked_on DATE,
    ADD COLUMN registered_by TEXT;
