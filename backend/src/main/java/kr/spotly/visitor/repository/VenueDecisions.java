package kr.spotly.visitor.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import kr.spotly.event.dto.CoordinateReading;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Repository
public class VenueDecisions {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final OperatorAccess access;

    public VenueDecisions(@Qualifier("eventDataSource") DataSource source,ObjectMapper json,OperatorAccess access) {
        this.db=new JdbcTemplate(source);
        this.json=json;
        this.access=access;
    }

    private static final String QUEUE = """
            SELECT v.id AS venue_id,e.id AS event_id,e.title,e.venue,i.id AS input_id,i.raw_coordinates::text AS raw,
                   src.original_url, prev.latitude,prev.longitude,last_review.id AS revision,
                   last_review.outcome,last_review.operator_decision
            FROM venue_catalog.venue v
            JOIN LATERAL (SELECT r.* FROM venue_catalog.coordinate_review r
                          WHERE r.venue_id=v.id ORDER BY reviewed_at DESC,id DESC LIMIT 1) last_review ON true
            JOIN venue_catalog.coordinate_input i ON i.id=last_review.input_id
            JOIN venue_catalog.event_venue ev ON ev.event_id=i.event_id AND ev.venue_id=v.id
            JOIN events e ON e.id=i.event_id
            LEFT JOIN LATERAL (SELECT original_url FROM event_sources s WHERE s.event_id=i.event_id
                           AND (i.provider IS NULL OR (s.provider=i.provider AND s.source_key=i.source_key))
                           ORDER BY s.provider,s.source_key LIMIT 1) src ON true
            LEFT JOIN venue_catalog.published_event_point p ON p.event_id=ev.event_id
            LEFT JOIN venue_catalog.coordinate_review prev ON prev.id=p.review_id
            """;

    public List<Map<String,Object>> queue(UUID member) {
        access.requireOperator(member);
        return db.queryForList(QUEUE+" ORDER BY (last_review.outcome='HELD') DESC,e.id");
    }

    public List<Map<String,Object>> history(UUID member,long venue) {
        access.requireOperator(member);
        return db.queryForList("""
                SELECT id,reviewed_at::text,outcome,reason,operator_decision,reviewed_by,latitude,longitude
                FROM venue_catalog.coordinate_review WHERE venue_id=? ORDER BY reviewed_at DESC,id DESC
                """,venue);
    }

    @Transactional("eventTransactionManager")
    public void decide(UUID member,long venue,long revision,String decision,String memo) {
        access.requireOperator(member);
        if (!List.of("APPROVE","REQUEST_CHANGES","REJECT").contains(decision) || memo.isBlank() || memo.length()>500)
            throw new ResponseStatusException(BAD_REQUEST);
        var locks=db.queryForList("SELECT id FROM venue_catalog.venue WHERE id=? FOR UPDATE",Long.class,venue);
        if (locks.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        var rows=db.queryForList(QUEUE+" WHERE ev.venue_id=? LIMIT 1",venue);
        if (rows.isEmpty() || ((Number)rows.getFirst().get("revision")).longValue()!=revision)
            throw new ResponseStatusException(CONFLICT);
        var row=rows.getFirst();
        JsonNode raw;
        try { raw=json.readTree(row.get("raw").toString()); }
        catch (com.fasterxml.jackson.core.JsonProcessingException invalid) { throw new ResponseStatusException(CONFLICT); }
        var point=CoordinateReading.from("latitude",raw.has("LAT") ? raw.get("LAT"):raw.get("latitude"),
                "longitude",raw.has("LOT") ? raw.get("LOT"):raw.get("longitude"));
        boolean approve="APPROVE".equals(decision);
        if (approve && !point.accepted()) throw new ResponseStatusException(BAD_REQUEST);
        db.update("""
                INSERT INTO venue_catalog.coordinate_review(input_id,venue_id,outcome,reason,reviewed_by,
                        latitude,longitude,operator_id,operator_decision) VALUES (?,?,?,?,?,?,?,?,?)
                """,row.get("input_id"),venue,approve?"ACCEPTED":"HELD",memo.strip(),member.toString(),
                approve?point.latitude():null,approve?point.longitude():null,member,decision);
    }
}
