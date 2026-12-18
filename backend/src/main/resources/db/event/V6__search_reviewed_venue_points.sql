SET LOCAL search_path TO pg_catalog, spotly_geo, public;

CREATE INDEX accepted_point_gist ON venue_catalog.coordinate_review
    USING gist (search_point) WHERE outcome = 'ACCEPTED';
CREATE INDEX events_by_venue ON venue_catalog.event_venue (venue_id);

-- 반경 조건을 과거 통과점에도 적용할 수 있지만, 그 장소에 더 최근 통과점이 있으면 후보에서 제외한다.
CREATE OR REPLACE VIEW venue_catalog.current_venue_point AS
SELECT r.venue_id, r.id AS review_id, r.input_id, r.search_point
FROM venue_catalog.coordinate_review r
WHERE r.outcome = 'ACCEPTED' AND NOT EXISTS (
    SELECT 1 FROM venue_catalog.coordinate_review newer
    WHERE newer.venue_id = r.venue_id AND newer.outcome = 'ACCEPTED'
      AND (newer.reviewed_at, newer.id) > (r.reviewed_at, r.id)
);

-- SQL 본문의 공간 타입과 함수는 마이그레이션 시 해석한다. 앱 연결의 search_path에 의존하지 않는다.
CREATE FUNCTION venue_catalog.nearby_venues(lon double precision, lat double precision, radius_m double precision)
RETURNS TABLE (venue_id bigint, meters double precision)
LANGUAGE sql STABLE PARALLEL SAFE
BEGIN ATOMIC
    SELECT p.venue_id, ST_Distance(p.search_point, center.point, true)
    FROM venue_catalog.current_venue_point p
    CROSS JOIN (SELECT ST_SetSRID(ST_MakePoint(lon, lat), 4326)::geography AS point) center
    WHERE ST_DWithin(p.search_point, center.point, radius_m, true);
END;
