package kr.spotly.visitor.repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import kr.spotly.visitor.dto.BookingReceipt;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class VisitorActivity {
    private static final String SOLD_OUT_FOR_MEMBER = """
                SELECT (
                    SELECT count(*) >= s.capacity AND count(*) FILTER (WHERE b.member_id=?) = 0
                    FROM visitor_booking b WHERE b.session_id=s.id AND b.canceled_at IS NULL
                )
                FROM event_session s WHERE s.id=?
                """;
    private final JdbcTemplate db;
    private final TransactionTemplate bookingTransaction;

    public VisitorActivity(@Qualifier("eventDataSource") DataSource source,
            @Qualifier("eventTransactionManager") PlatformTransactionManager transactions) {
        bookingTransaction = new TransactionTemplate(transactions);
        db = new JdbcTemplate(source);
    }

    public List<Map<String,Object>> saved(UUID member) {
        return db.queryForList("""
                SELECT e.id,e.title,e.start_date::text,e.end_date::text,e.fee,e.fee_text,
                       CASE WHEN p.event_id IS NULL THEN e.venue ELSE p.venue_name END AS venue
                FROM visitor_saved_event v JOIN events e ON e.id=v.event_id
                LEFT JOIN venue_catalog.published_event_point p ON p.event_id=e.id
                WHERE v.member_id=? ORDER BY v.saved_at DESC,e.id
                """, member);
    }

    public void save(UUID member, long event) {
        if (db.update("""
                INSERT INTO visitor_saved_event(member_id,event_id) SELECT ?,id FROM events WHERE id=?
                ON CONFLICT DO NOTHING
                """,member,event) == 0 && !exists(event)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    public boolean exists(long event) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT FROM events WHERE id=?)",Boolean.class,event));
    }

    public void unsave(UUID member,long event) {
        db.update("DELETE FROM visitor_saved_event WHERE member_id=? AND event_id=?",member,event);
    }

    public List<Map<String,Object>> sessions(long event) {
        return db.queryForList("""
                SELECT s.id,s.starts_at::text,s.cancel_before::text,s.meeting_place,s.capacity,
                  s.capacity-(SELECT count(*) FROM visitor_booking b WHERE b.session_id=s.id AND canceled_at IS NULL) AS remaining
                FROM event_session s WHERE s.event_id=? AND s.starts_at>now() AND s.cancel_before>now() ORDER BY s.starts_at
                """,event);
    }

    public UUID reserve(UUID member, long session) {
        checkAvailability(member, session);
        return bookingTransaction.execute(status -> reserveUnderLock(member, session)).receipt().id();
    }

    protected void checkAvailability(UUID member, long session) {
        var failure = availabilityFailure(member, session);
        if (failure != null) throw new ResponseStatusException(failure);
    }

    public BookingReceipt reserve(UUID member, long session, UUID requestId) {
        // 같은 DB 호출에서 좌석과 신청 결과를 함께 커밋하고, 그 결과를 HTTP 응답으로 변환한다.
        var receipt = db.queryForObject("SELECT result, receipt_id FROM reserve_visitor_seat(?,?,?)",
                (rs, row) -> new BookingReceipt(rs.getObject("receipt_id", UUID.class), rs.getString("result")),
                member, session, requestId);
        return switch (receipt.status()) {
            case "CONFIRMED", "CANCELED" -> receipt;
            case "NOT_FOUND" -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            case "REJECTED" -> throw new ResponseStatusException(HttpStatus.CONFLICT);
            default -> throw new IllegalStateException("알 수 없는 예약 요청 결과");
        };
    }

    private HttpStatus availabilityFailure(UUID member, long session) {
        // 이 조회로는 만석만 거절한다. 본인 재신청은 잠금 뒤 기존 영수증을 돌려준다.
        var full = db.queryForList(SOLD_OUT_FOR_MEMBER, Boolean.class, member, session);
        if (full.isEmpty()) return HttpStatus.NOT_FOUND;
        return full.getFirst() ? HttpStatus.CONFLICT : null;
    }

    private Decision reserveUnderLock(UUID member, long session) {
        var locked = db.queryForList("SELECT id FROM event_session WHERE id=? FOR UPDATE", Long.class, session);
        if (locked.isEmpty()) return Decision.failure(HttpStatus.NOT_FOUND);

        // 잠금을 얻은 뒤 새 문장에서 다른 트랜잭션이 방금 확정한 예약도 확인한다.
        var mine = db.queryForList("SELECT id FROM visitor_booking WHERE member_id=? AND session_id=? AND canceled_at IS NULL",
                UUID.class,member,session);
        if (!mine.isEmpty()) return new Decision(HttpStatus.OK, mine.getFirst(), false);
        UUID id = UUID.randomUUID();
        int inserted = db.update("""
                INSERT INTO visitor_booking(id,member_id,session_id,booked_at)
                SELECT ?,?,s.id,accepted.at FROM event_session s CROSS JOIN (SELECT clock_timestamp() AS at) accepted
                WHERE s.id=? AND s.cancel_before>accepted.at AND s.starts_at>accepted.at AND s.capacity>(
                    SELECT count(*) FROM visitor_booking WHERE session_id=s.id AND canceled_at IS NULL)
                """,id,member,session);
        if (inserted == 0) return Decision.failure(HttpStatus.CONFLICT);
        return new Decision(HttpStatus.OK, id, false);
    }

    private record Decision(HttpStatus status, UUID id, boolean canceled) {
        static Decision failure(HttpStatus status) {
            return new Decision(status, null, false);
        }

        BookingReceipt receipt() {
            if (status != HttpStatus.OK) throw new ResponseStatusException(status);
            return new BookingReceipt(id, canceled ? "CANCELED" : "CONFIRMED");
        }
    }

    public List<Map<String,Object>> bookings(UUID member) {
        return db.queryForList("""
                SELECT b.id,e.id AS event_id,e.title,s.starts_at::text,s.meeting_place,s.cancel_before::text,
                    e.start_date::text,e.end_date::text,e.fee,e.fee_text,
                    CASE WHEN p.event_id IS NULL THEN e.venue ELSE p.venue_name END AS venue,
                    b.canceled_at IS NOT NULL AS canceled,s.cancel_before>now() AS cancelable
                FROM visitor_booking b JOIN event_session s ON s.id=b.session_id JOIN events e ON e.id=s.event_id
                LEFT JOIN venue_catalog.published_event_point p ON p.event_id=e.id
                WHERE b.member_id=? ORDER BY (b.canceled_at IS NULL AND s.starts_at>now()) DESC,s.starts_at,b.id
                """,member);
    }

    public void cancel(UUID member, UUID id) {
        int changed = db.update("""
                UPDATE visitor_booking b SET canceled_at=COALESCE(b.canceled_at,clock_timestamp())
                FROM event_session s WHERE s.id=b.session_id AND b.id=? AND b.member_id=?
                AND (b.canceled_at IS NOT NULL OR s.cancel_before>clock_timestamp())
                """,id,member);
        if (changed == 0) {
            boolean own = Boolean.TRUE.equals(db.queryForObject(
                    "SELECT EXISTS(SELECT FROM visitor_booking WHERE id=? AND member_id=?)",Boolean.class,id,member));
            throw new ResponseStatusException(own ? HttpStatus.CONFLICT : HttpStatus.NOT_FOUND);
        }
    }
}
