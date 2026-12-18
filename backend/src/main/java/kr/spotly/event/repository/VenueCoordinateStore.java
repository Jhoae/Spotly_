package kr.spotly.event.repository;

import java.util.Objects;
import kr.spotly.event.dto.CoordinateReading;
import org.springframework.jdbc.core.JdbcTemplate;

/** 수집·관리자 저장 트랜잭션 안에서 호출한다. 같은 원문과 판정의 연속 재전송은 생략한다. */
final class VenueCoordinateStore {
    private final JdbcTemplate db;

    VenueCoordinateStore(JdbcTemplate db) {
        this.db = db;
    }

    private record Link(long venueId, String name) {}

    void record(long eventId, String provider, String key, String name, CoordinateReading input) {
        // 출처별 잠금에 더해, 서로 다른 출처가 같은 행사의 장소를 동시에 바꾸는 경우도 직렬화한다.
        db.queryForObject("SELECT id FROM events WHERE id=? FOR UPDATE", Long.class, eventId);
        var links = db.query("SELECT venue_id,reported_name FROM venue_catalog.event_venue WHERE event_id=?",
                (rs, n) -> new Link(rs.getLong(1), rs.getString(2)), eventId);
        long venueId;
        if (links.isEmpty() || !Objects.equals(name, links.getFirst().name())) {
            venueId = db.queryForObject("INSERT INTO venue_catalog.venue(display_name) VALUES (?) RETURNING id", Long.class, name);
            db.update("""
                    INSERT INTO venue_catalog.event_venue(event_id,venue_id,reported_name) VALUES (?,?,?)
                    ON CONFLICT (event_id) DO UPDATE SET venue_id=EXCLUDED.venue_id, reported_name=EXCLUDED.reported_name
                    """, eventId, venueId, name);
        } else {
            venueId = links.getFirst().venueId();
        }
        db.queryForObject("SELECT id FROM venue_catalog.venue WHERE id=? FOR UPDATE", Long.class, venueId);
        var inputs = db.queryForList("""
                SELECT id FROM venue_catalog.coordinate_input WHERE event_id=? AND provider=? AND source_key=?
                AND raw_coordinates=?::jsonb AND source_crs='EPSG:4326' ORDER BY id LIMIT 1
                """, Long.class, eventId, provider, key, input.rawJson());
        long inputId = inputs.isEmpty() ? db.queryForObject("""
                INSERT INTO venue_catalog.coordinate_input(event_id,origin,provider,source_key,raw_coordinates,source_crs)
                VALUES (?,'SOURCE',?,?,?::jsonb,'EPSG:4326') RETURNING id
                """, Long.class, eventId, provider, key, input.rawJson()) : inputs.getFirst();
        // 같은 원문이 A → B → A로 되돌아오면 원본 A를 재사용하고 새 판정 시각을 기록한다.
        var latest = db.queryForList("""
                SELECT r.input_id FROM venue_catalog.coordinate_review r
                JOIN venue_catalog.coordinate_input i ON i.id=r.input_id
                WHERE r.venue_id=? AND i.event_id=? AND i.provider=? AND i.source_key=?
                ORDER BY r.reviewed_at DESC,r.id DESC LIMIT 1
                """, Long.class, venueId, eventId, provider, key);
        if (latest.isEmpty() || latest.getFirst() != inputId) {
            String reason = input.reason();
            if (input.accepted() && Boolean.TRUE.equals(db.queryForObject("""
                    SELECT EXISTS (SELECT FROM venue_catalog.current_venue_point p
                        JOIN venue_catalog.coordinate_review r ON r.id=p.review_id
                        WHERE p.venue_id=? AND (r.longitude<>? OR r.latitude<>?))
                    """, Boolean.class, venueId, input.longitude(), input.latitude()))) {
                reason = "SOURCE_COORDINATES_CHANGED";
            }
            db.update("""
                    INSERT INTO venue_catalog.coordinate_review(input_id,venue_id,outcome,reviewed_by,reason,longitude,latitude)
                    VALUES (?,?,?,'wgs84-range-v1',?,?,?)
                    """, inputId, venueId, input.accepted() ? "ACCEPTED" : "HELD", reason, input.longitude(), input.latitude());
        }
        // 새 장소에 승인점이 없으면 이전 좌표를 비우고, 이미 같은 값이면 호환 열을 다시 쓰지 않는다.
        db.update("""
                UPDATE events e SET latitude=r.latitude, longitude=r.longitude
                FROM venue_catalog.event_venue v
                LEFT JOIN venue_catalog.current_venue_point p ON p.venue_id=v.venue_id
                LEFT JOIN venue_catalog.coordinate_review r ON r.id=p.review_id
                WHERE v.event_id=e.id AND e.id=?
                  AND (e.latitude,e.longitude) IS DISTINCT FROM (r.latitude,r.longitude)
                """, eventId);
    }
}
