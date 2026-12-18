ALTER TABLE event_import_items
    ADD COLUMN notice_title text,
    ADD COLUMN notice_venue text,
    ADD COLUMN notice_url text,
    ADD CONSTRAINT verified_schedule_notice CHECK (
        (notice_title IS NULL AND notice_url IS NULL AND notice_venue IS NULL)
        OR (outcome = 'REJECTED' AND source_key IS NOT NULL AND notice_title IS NOT NULL AND notice_url IS NOT NULL)
    );

CREATE INDEX ix_import_items_schedule_notice ON event_import_items(source_key, run_id DESC, row_index DESC)
    WHERE notice_title IS NOT NULL;

-- 날짜가 확인되어 같은 출처의 행사로 등록되면 일정 확인 목록에서 사라진다.
CREATE VIEW unresolved_event_schedules AS
SELECT DISTINCT ON (r.provider, i.source_key)
       r.provider, i.source_key, i.notice_title AS title, i.notice_venue AS venue, i.notice_url AS original_url
FROM event_import_items i
JOIN event_import_runs r ON r.id = i.run_id
WHERE i.notice_title IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM event_sources s WHERE s.provider = r.provider AND s.source_key = i.source_key
)
ORDER BY r.provider, i.source_key, i.run_id DESC, i.row_index DESC;
