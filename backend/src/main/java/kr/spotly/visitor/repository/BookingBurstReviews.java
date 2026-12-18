package kr.spotly.visitor.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import kr.spotly.visitor.dto.ObservationGapMinute;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class BookingBurstReviews {
    private final JdbcTemplate db;
    private final OperatorAccess access;

    public BookingBurstReviews(@Qualifier("eventDataSource") DataSource source, OperatorAccess access) {
        db = new JdbcTemplate(source);
        this.access = access;
    }

    public void record(UUID member, long session, Instant start, Instant end, int count) {
        db.update("""
                INSERT INTO booking_burst_review(member_id,requested_session,window_start,detected_at,observed_requests)
                VALUES (?,?,?,?,?) ON CONFLICT (member_id) WHERE decision IS NULL DO NOTHING
                """, member, session, Timestamp.from(start), Timestamp.from(end), count);
    }

    public List<Map<String,Object>> list(UUID operator, boolean completed) {
        access.requireOperator(operator);
        String filter = completed ? "r.decision IS NOT NULL ORDER BY r.reviewed_at DESC, r.id DESC"
                : "r.decision IS NULL ORDER BY r.id";
        return db.queryForList("""
                SELECT r.id,r.member_id,r.requested_session,e.title,r.window_start::text,r.detected_at::text,
                       r.observed_requests,round(extract(epoch from r.detected_at-r.window_start)*1000,1) AS interval_ms,
                       r.decision,r.reviewed_at::text
                FROM booking_burst_review r LEFT JOIN event_session s ON s.id=r.requested_session
                LEFT JOIN events e ON e.id=s.event_id WHERE
                """ + filter + " LIMIT 50");
    }

    public void storeGapMinutes(List<ObservationGapMinute> gaps, Instant cutoff) {
        var minutes = gaps.stream().map(gap -> gap.minute().toString()).toArray();
        var reasons = gaps.stream().map(gap -> gap.reason().name()).toArray();
        db.update("""
                INSERT INTO booking_observation_gap(minute_start,reason)
                SELECT * FROM unnest(?::timestamptz[], ?::text[]) ON CONFLICT DO NOTHING
                """, new SqlArrayValue("timestamptz", minutes), new SqlArrayValue("text", reasons));
        db.update("DELETE FROM booking_observation_gap WHERE minute_start < ?", Timestamp.from(cutoff));
    }

    public List<ObservationGapMinute> gapMinutesSince(Instant cutoff) {
        return db.query("SELECT minute_start,reason FROM booking_observation_gap WHERE minute_start >= ?",
                (row, index) -> new ObservationGapMinute(row.getTimestamp(1).toInstant(),
                        ObservationGapMinute.Reason.valueOf(row.getString(2))), Timestamp.from(cutoff));
    }

    public void review(UUID operator, long id, String decision) {
        access.requireOperator(operator);
        if (!List.of("DISMISSED", "SUSPICIOUS").contains(decision))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (db.update("""
                UPDATE booking_burst_review SET decision=?, reviewed_by=?, reviewed_at=clock_timestamp()
                WHERE id=? AND decision IS NULL
                """, decision, operator, id) == 0) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
}
