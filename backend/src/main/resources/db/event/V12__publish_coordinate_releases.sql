SET LOCAL search_path TO pg_catalog, spotly_geo, public;

CREATE TABLE venue_catalog.point_release (
    release_id uuid PRIMARY KEY,
    prepared_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

-- 검수 이력은 V5부터 불변이다. 장소가 재배정되어도 복귀할 수 있도록 행사 연결까지 고정한다.
CREATE TABLE venue_catalog.release_event_point (
    release_id uuid NOT NULL REFERENCES venue_catalog.point_release,
    event_id bigint NOT NULL REFERENCES public.events,
    venue_id bigint NOT NULL REFERENCES venue_catalog.venue,
    review_id bigint NOT NULL REFERENCES venue_catalog.coordinate_review,
    venue_name text,
    district text,
    PRIMARY KEY (release_id, event_id)
);

CREATE TABLE venue_catalog.point_publication (
    singleton boolean PRIMARY KEY CHECK (singleton),
    revision bigint NOT NULL DEFAULT 0,
    release_id uuid REFERENCES venue_catalog.point_release
);
INSERT INTO venue_catalog.point_publication(singleton) VALUES (true);

CREATE TABLE venue_catalog.point_switch (
    operation_id uuid PRIMARY KEY,
    revision bigint NOT NULL UNIQUE,
    previous_id uuid REFERENCES venue_catalog.point_release,
    release_id uuid NOT NULL REFERENCES venue_catalog.point_release,
    switched_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE FUNCTION venue_catalog.prepare_point_release(target uuid) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO venue_catalog.point_release(release_id) VALUES (target) ON CONFLICT DO NOTHING;
    IF NOT FOUND THEN RETURN; END IF;
    -- 한 SQL 문장의 MVCC 스냅샷에서 연결과 좌표를 함께 읽는다. 실패 시 헤더와 행 모두 롤백한다.
    INSERT INTO venue_catalog.release_event_point(release_id,event_id,venue_id,review_id,venue_name,district)
    SELECT target, ev.event_id, ev.venue_id, p.review_id, e.venue, e.district
    FROM venue_catalog.event_venue ev JOIN venue_catalog.current_venue_point p USING (venue_id)
    JOIN public.events e ON e.id=ev.event_id;
END
$$;

CREATE FUNCTION venue_catalog.switch_point_release(operation uuid, expected_revision bigint, target uuid)
RETURNS bigint LANGUAGE plpgsql AS $$
DECLARE
    active venue_catalog.point_publication%ROWTYPE;
    receipt venue_catalog.point_switch%ROWTYPE;
BEGIN
    SELECT * INTO STRICT active FROM venue_catalog.point_publication WHERE singleton FOR UPDATE;
    SELECT * INTO receipt FROM venue_catalog.point_switch WHERE operation_id = operation;
    IF FOUND THEN
        IF receipt.release_id IS DISTINCT FROM target OR receipt.revision - 1 IS DISTINCT FROM expected_revision THEN
            RAISE EXCEPTION 'operation already used for another publication' USING ERRCODE = '22023';
        END IF;
        RETURN receipt.revision;
    END IF;
    IF active.revision IS DISTINCT FROM expected_revision THEN
        RAISE EXCEPTION 'unexpected active coordinate revision' USING ERRCODE = '40001';
    END IF;
    INSERT INTO venue_catalog.point_switch(operation_id, revision, previous_id, release_id)
    VALUES (operation, active.revision + 1, active.release_id, target);
    UPDATE venue_catalog.point_publication SET revision = active.revision + 1, release_id = target WHERE singleton;
    RETURN active.revision + 1;
END
$$;
REVOKE EXECUTE ON FUNCTION venue_catalog.prepare_point_release(uuid),
    venue_catalog.switch_point_release(uuid,bigint,uuid) FROM PUBLIC;

-- 첫 명시적 배포 전에는 V11의 실시간 검수점이 보인다. 활성 묶음에 없는 행사는 좌표 미제공이다.
CREATE VIEW venue_catalog.published_event_point AS
SELECT ev.event_id, ev.venue_id, p.review_id, p.search_point, e.venue AS venue_name, e.district
FROM venue_catalog.event_venue ev JOIN venue_catalog.current_venue_point p USING (venue_id)
JOIN public.events e ON e.id=ev.event_id
WHERE (SELECT release_id FROM venue_catalog.point_publication WHERE singleton) IS NULL
UNION ALL
SELECT m.event_id, m.venue_id, m.review_id, r.search_point, m.venue_name, m.district
FROM venue_catalog.release_event_point m JOIN venue_catalog.coordinate_review r ON r.id = m.review_id
WHERE m.release_id = (SELECT release_id FROM venue_catalog.point_publication WHERE singleton);

CREATE FUNCTION venue_catalog.nearby_event_points(lon double precision, lat double precision, radius_m double precision)
RETURNS TABLE (event_id bigint, venue_id bigint, review_id bigint, meters double precision, venue_name text, district text)
LANGUAGE sql STABLE PARALLEL SAFE
BEGIN ATOMIC
    SELECT p.event_id, p.venue_id, p.review_id, ST_Distance(p.search_point, c.point, true), p.venue_name, p.district
    FROM venue_catalog.published_event_point p
    CROSS JOIN (SELECT ST_SetSRID(ST_MakePoint(lon, lat), 4326)::geography AS point) c
    WHERE ST_DWithin(p.search_point, c.point, radius_m, true);
END;
