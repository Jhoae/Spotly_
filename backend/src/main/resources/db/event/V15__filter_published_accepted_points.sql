SET LOCAL search_path TO pg_catalog, spotly_geo, public;

CREATE OR REPLACE FUNCTION venue_catalog.nearby_event_points(lon double precision, lat double precision, radius_m double precision)
RETURNS TABLE (event_id bigint, venue_id bigint, review_id bigint, meters double precision, venue_name text, district text)
LANGUAGE sql STABLE PARALLEL SAFE
BEGIN ATOMIC
    -- 공간 조건의 추정 오차가 큰 경우에도 장소 연결을 위해 비싼 후보 탐색을 반복하지 않는다.
    WITH nearby AS MATERIALIZED (
        SELECT p.venue_id, p.review_id, p.search_point
        FROM venue_catalog.current_venue_point p
        WHERE (SELECT release_id FROM venue_catalog.point_publication WHERE singleton) IS NULL
          AND ST_DWithin(p.search_point, ST_SetSRID(ST_MakePoint(lon,lat),4326)::geography, radius_m, true)
    )
    SELECT ev.event_id, n.venue_id, n.review_id,
           ST_Distance(n.search_point, ST_SetSRID(ST_MakePoint(lon,lat),4326)::geography, true),
           e.venue, e.district
    FROM nearby n
    JOIN venue_catalog.event_venue ev ON ev.venue_id=n.venue_id
    JOIN public.events e ON e.id=ev.event_id
    UNION ALL
    -- 공개 버전이 있으면 당시의 행사 연결과 장소명만 사용한다.
    SELECT m.event_id, m.venue_id, m.review_id,
           ST_Distance(r.search_point, ST_SetSRID(ST_MakePoint(lon,lat),4326)::geography, true),
           m.venue_name, m.district
    FROM venue_catalog.release_event_point m
    JOIN venue_catalog.coordinate_review r ON r.id=m.review_id
    -- 공개 당시의 검수 번호를 유지하면서 승인점 부분 인덱스의 조건을 명시한다.
    WHERE r.outcome='ACCEPTED' AND m.release_id=(SELECT release_id FROM venue_catalog.point_publication WHERE singleton)
      AND ST_DWithin(r.search_point, ST_SetSRID(ST_MakePoint(lon,lat),4326)::geography, radius_m, true);
END;
