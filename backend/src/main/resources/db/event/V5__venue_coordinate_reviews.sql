-- 정상 서비스 계정은 관리자가 준비한 확장을 사용한다.
SET LOCAL search_path TO public, spotly_geo;
CREATE SCHEMA IF NOT EXISTS spotly_geo;
CREATE EXTENSION IF NOT EXISTS postgis WITH SCHEMA spotly_geo;

-- 기존 행사와 출처를 같은 시점의 데이터로 이관한다.
LOCK TABLE events, event_sources IN SHARE ROW EXCLUSIVE MODE;
CREATE SCHEMA venue_catalog;

CREATE TABLE venue_catalog.venue (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    display_name text,
    -- 이관 재실행용 키. 행사장 이름에는 유일 제약을 걸지 않는다.
    legacy_event_id bigint UNIQUE REFERENCES events(id)
);

CREATE TABLE venue_catalog.event_venue (
    event_id bigint PRIMARY KEY REFERENCES events(id),
    venue_id bigint NOT NULL REFERENCES venue_catalog.venue(id),
    reported_name text
);

-- 실제 입력이 가리키는 출처가 같은 행사에 속해야 한다.
ALTER TABLE event_sources ADD UNIQUE (event_id, provider, source_key);
CREATE TABLE venue_catalog.coordinate_input (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id bigint NOT NULL REFERENCES events(id),
    origin text NOT NULL CHECK (origin IN ('SOURCE', 'LEGACY_EVENT')),
    provider varchar(64) COLLATE source_identifier,
    source_key varchar(191) COLLATE source_identifier,
    raw_coordinates jsonb NOT NULL CHECK (jsonb_typeof(raw_coordinates) = 'object'),
    source_crs text,
    recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CHECK ((origin = 'SOURCE' AND provider IS NOT NULL AND source_key IS NOT NULL)
        OR (origin = 'LEGACY_EVENT' AND provider IS NULL AND source_key IS NULL)),
    FOREIGN KEY (event_id, provider, source_key) REFERENCES event_sources(event_id, provider, source_key)
);
CREATE UNIQUE INDEX one_legacy_input_per_event ON venue_catalog.coordinate_input(event_id)
    WHERE origin = 'LEGACY_EVENT';

CREATE TABLE venue_catalog.coordinate_review (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    input_id bigint NOT NULL REFERENCES venue_catalog.coordinate_input(id),
    venue_id bigint NOT NULL REFERENCES venue_catalog.venue(id),
    outcome text NOT NULL CHECK (outcome IN ('ACCEPTED', 'HELD')),
    reviewed_by text NOT NULL CHECK (btrim(reviewed_by) <> ''),
    reviewed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    reason text NOT NULL CHECK (btrim(reason) <> ''),
    longitude double precision CHECK (longitude BETWEEN -180 AND 180),
    latitude double precision CHECK (latitude BETWEEN -90 AND 90),
    search_point geography(Point,4326) GENERATED ALWAYS AS
        (ST_SetSRID(ST_MakePoint(longitude, latitude), 4326)::geography) STORED,
    CHECK ((outcome = 'ACCEPTED' AND latitude IS NOT NULL AND longitude IS NOT NULL)
        OR (outcome = 'HELD' AND latitude IS NULL AND longitude IS NULL))
);

-- 검수 당시 입력의 행사와 장소를 대조한다. 이후 행사 장소를 바꿔도 당시 검수 위치는 보존된다.
CREATE FUNCTION venue_catalog.check_review_venue() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM venue_catalog.coordinate_input i
        JOIN venue_catalog.event_venue ev ON ev.event_id = i.event_id
        WHERE i.id = NEW.input_id AND ev.venue_id = NEW.venue_id
        FOR SHARE OF ev;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'coordinate input and reviewed venue do not match' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER check_review_venue BEFORE INSERT ON venue_catalog.coordinate_review
    FOR EACH ROW EXECUTE FUNCTION venue_catalog.check_review_venue();

CREATE FUNCTION venue_catalog.keep_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'append a new coordinate input or review to record corrections' USING ERRCODE = '23514';
END
$$;
CREATE TRIGGER keep_input_history BEFORE UPDATE OR DELETE ON venue_catalog.coordinate_input
    FOR EACH ROW EXECUTE FUNCTION venue_catalog.keep_history();
CREATE TRIGGER keep_review_history BEFORE UPDATE OR DELETE ON venue_catalog.coordinate_review
    FOR EACH ROW EXECUTE FUNCTION venue_catalog.keep_history();

-- 새 입력을 보류해도 이미 확인한 점이 있으면 그 점을 계속 쓴다.
CREATE VIEW venue_catalog.current_venue_point AS
SELECT DISTINCT ON (venue_id) venue_id, id AS review_id, input_id, search_point
FROM venue_catalog.coordinate_review
WHERE outcome = 'ACCEPTED'
ORDER BY venue_id, reviewed_at DESC, id DESC;

CREATE INDEX input_by_source ON venue_catalog.coordinate_input(event_id, provider, source_key);
CREATE INDEX review_by_venue ON venue_catalog.coordinate_review(venue_id, reviewed_at DESC, id DESC);

-- 쓰기가 없는 스냅샷에서 세 문장을 같은 트랜잭션으로 실행한다.
-- 기존 장소 ID가 없으므로 동명 행사를 합치지 않고 각 행사에 임시 장소를 연결한다.
INSERT INTO venue_catalog.venue (legacy_event_id, display_name)
SELECT e.id, e.venue FROM events e
WHERE NOT EXISTS (SELECT 1 FROM venue_catalog.event_venue ev WHERE ev.event_id = e.id)
ON CONFLICT (legacy_event_id) DO NOTHING;

INSERT INTO venue_catalog.event_venue (event_id, venue_id, reported_name)
SELECT legacy_event_id, id, display_name FROM venue_catalog.venue WHERE legacy_event_id IS NOT NULL
ON CONFLICT (event_id) DO NOTHING;

-- 기존 숫자와 NULL을 그대로 남긴다. 수집 당시의 원문, 좌표계, 검수 시각은 복원할 수 없다.
INSERT INTO venue_catalog.coordinate_input (event_id, origin, raw_coordinates)
SELECT id, 'LEGACY_EVENT', jsonb_build_object('latitude', latitude, 'longitude', longitude) FROM events
ON CONFLICT (event_id) WHERE origin = 'LEGACY_EVENT' DO NOTHING;
