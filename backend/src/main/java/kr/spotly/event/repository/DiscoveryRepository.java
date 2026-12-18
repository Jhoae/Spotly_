package kr.spotly.event.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import kr.spotly.event.dto.EventSearchFilter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

@Repository
public class DiscoveryRepository {
    private final NamedParameterJdbcTemplate db;

    public DiscoveryRepository(@Qualifier("eventDataSource") DataSource source) {
        db = new NamedParameterJdbcTemplate(source);
    }

    public List<Map<String,Object>> search(LocalDate first, LocalDate last, EventSearchFilter filter,String term) {
        filter.validateLocation(false);
        String distance = filter.hasCenter() ? "p.meters" : "NULL::double precision";
        String venue = "CASE WHEN p.event_id IS NULL THEN e.venue ELSE p.venue_name END";
        String district = "CASE WHEN p.event_id IS NULL THEN e.district ELSE p.district END";
        String sql = """
                SELECT e.id,e.title,e.start_date::text,e.end_date::text,%s AS district,%s AS venue,e.category,e.fee,e.fee_text,
                  e.image_url,r.latitude,r.longitude,
                  (SELECT count(*) FROM visitor_saved_event v WHERE v.event_id=e.id AND v.saved_at>=now()-interval '7 days') AS saves,
                """.formatted(district, venue) + distance + """
                 AS meters FROM events e
                """;
        sql += filter.hasCenter()
                ? " JOIN venue_catalog.nearby_event_points(:lon,:lat,:radius) p ON p.event_id=e.id "
                : " LEFT JOIN venue_catalog.published_event_point p ON p.event_id=e.id ";
        sql += "LEFT JOIN venue_catalog.coordinate_review r ON r.id=p.review_id ";
        sql += """
                 WHERE e.start_date<=:last AND e.end_date>=:first AND
                 (:term='' OR strpos(lower(concat_ws(' ',e.title,%s,e.category,%s)),lower(:term))>0)
                """.formatted(venue, district);
        if (filter.category()!=null) sql += " AND btrim(e.category)=:category";
        if (filter.fee()!=EventSearchFilter.Fee.ALL) sql += " AND e.fee=:fee";
        sql += " ORDER BY meters NULLS LAST, greatest(e.start_date,:first),e.end_date,e.id";
        var params = new MapSqlParameterSource("first",first).addValue("last",last).addValue("term",term.strip())
                .addValue("category",filter.category()).addValue("fee",filter.fee().name())
                .addValue("lon",filter.longitude()).addValue("lat",filter.latitude()).addValue("radius",filter.radiusMeters());
        return db.queryForList(sql,params);
    }

    public List<Map<String,Object>> recentViews(LocalDate today, Map<Long,Long> counts) {
        if (counts.isEmpty()) return List.of();
        var ids = counts.keySet().toArray();
        var views = counts.values().toArray();
        return db.queryForList("""
                SELECT e.id, e.title, e.start_date::text, e.end_date::text,
                       CASE WHEN p.event_id IS NULL THEN e.venue ELSE p.venue_name END AS venue,
                       e.image_url, v.views
                FROM unnest(:ids::bigint[], :views::bigint[]) AS v(id, views)
                JOIN events e ON e.id = v.id
                LEFT JOIN venue_catalog.published_event_point p ON p.event_id = e.id
                WHERE e.end_date >= :today
                ORDER BY v.views DESC, e.id
                LIMIT 5
                """, Map.of("ids", new SqlArrayValue("bigint", ids),
                           "views", new SqlArrayValue("bigint", views), "today", today));
    }

    public List<Map<String,Object>> places() {
        return db.queryForList("""
                SELECT 'venue-' || min(p.venue_id) AS key, concat_ws(' · ',p.district,p.venue_name) AS label,
                       r.latitude,r.longitude
                FROM venue_catalog.published_event_point p
                JOIN venue_catalog.coordinate_review r ON r.id=p.review_id
                WHERE nullif(trim(p.venue_name),'') IS NOT NULL
                GROUP BY p.district,p.venue_name,r.latitude,r.longitude ORDER BY label,key
                """,Map.of());
    }

    public record ScheduleNotice(String title, String venue, String originalUrl) {}

    public List<ScheduleNotice> unconfirmedSchedules(String term) {
        return db.query("""
                SELECT title, venue, original_url FROM unresolved_event_schedules
                WHERE :term='' OR strpos(lower(concat_ws(' ',title,venue)), lower(:term))>0
                ORDER BY title, provider, source_key
                """, Map.of("term",term.strip()),
                (row,index) -> new ScheduleNotice(row.getString("title"), row.getString("venue"), row.getString("original_url")));
    }

    public Map<String,Object> admission(long id) {
        var items=db.queryForList("""
                SELECT e.image_url,e.organizer_url,e.booking_url,e.free_entry,e.schedule_text,
                    CASE WHEN p.event_id IS NULL THEN e.district ELSE p.district END AS district,p.venue_name AS published_venue,
                    r.latitude,r.longitude FROM events e LEFT JOIN venue_catalog.published_event_point p ON p.event_id=e.id
                    LEFT JOIN venue_catalog.coordinate_review r ON r.id=p.review_id WHERE e.id=:id
                """,Map.of("id",id));
        if (items.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        return items.getFirst();
    }
}
