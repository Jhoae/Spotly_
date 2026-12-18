CREATE OR REPLACE VIEW venue_catalog.current_venue_point AS
SELECT r.venue_id, r.id AS review_id, r.input_id, r.search_point
FROM venue_catalog.coordinate_review r
WHERE r.outcome = 'ACCEPTED'
  AND r.id = (
      -- 반경 밖으로 옮겨 간 장소도 판별할 수 있도록 최신 승인은 반경 제한 없이 찾는다.
      SELECT latest.id
      FROM venue_catalog.coordinate_review latest
      WHERE latest.venue_id = r.venue_id AND latest.outcome = 'ACCEPTED'
      ORDER BY latest.reviewed_at DESC, latest.id DESC
      LIMIT 1
  );
