package kr.spotly.event.repository;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import kr.spotly.event.dto.EventCalendar;
import kr.spotly.event.dto.EventListItem;
import kr.spotly.event.dto.EventSearchFilter;
import kr.spotly.event.dto.EventSummary;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class EventSearchRepository {
    private static final String OVERLAPS = "start_date <= :last AND end_date >= :first";
    private static final String CATEGORY = "NULLIF(btrim(category, E' \\t\\n\\r\\f'), '')";
    private final NamedParameterJdbcTemplate db;

    public EventSearchRepository(@Qualifier("eventDataSource") DataSource source) {
        db = new NamedParameterJdbcTemplate(source);
    }

    public List<String> categories() {
        String sql = "SELECT name FROM (SELECT DISTINCT " + CATEGORY + " AS name FROM events) categories"
                + " WHERE name IS NOT NULL ORDER BY name COLLATE \"C\"";
        return db.queryForList(sql, Map.of(), String.class);
    }

    public List<EventSummary> closestDates(LocalDate date) {
        String sql = """
                SELECT id, title, start_date, end_date
                  FROM events
                 ORDER BY greatest(start_date - :date, :date - end_date, 0),
                          (start_date > :date) DESC, id
                 LIMIT 3
                """;
        return db.query(sql, Map.of("date", date), (rs, row) -> new EventSummary(
                rs.getLong("id"), rs.getString("title"), rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class)));
    }

    public List<EventListItem> onDate(LocalDate date, EventSearchFilter filter) {
        String sql = """
                SELECT id, title, start_date, end_date, category, fee, meters,
                       ARRAY(SELECT DISTINCT s.provider FROM event_sources s
                             WHERE s.event_id = matched.id ORDER BY s.provider) AS providers
                """ + matchingEvents(OVERLAPS, filter) + (filter.hasCenter() ? " ORDER BY meters, id" : " ORDER BY id");
        return db.query(sql, parameters(date, date, filter), (rs, row) -> new EventListItem(
                rs.getLong("id"), rs.getString("title"), rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class), rs.getString("category"), rs.getString("fee"),
                Arrays.asList((String[]) rs.getArray("providers").getArray()), rs.getObject("meters", Double.class)));
    }

    public EventCalendar calendar(YearMonth month, EventSearchFilter filter) {
        var params = parameters(month.atDay(1), month.atEndOfMonth(), filter);
        String sql = "SELECT id, title, start_date, end_date " + matchingEvents(OVERLAPS, filter) + " ORDER BY id";
        List<EventSummary> events = db.query(sql, params, (rs, row) -> new EventSummary(
                rs.getLong("id"), rs.getString("title"), rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class)));
        if (!events.isEmpty()) return new EventCalendar(events, null, null);

        String adjacent = """
                SELECT MAX(end_date) FILTER (WHERE end_date < :first) AS previous_day,
                       MIN(start_date) FILTER (WHERE start_date > :last) AS next_day
                """ + matchingEvents("end_date < :first OR start_date > :last", filter);
        return db.queryForObject(adjacent, params, (rs, row) -> new EventCalendar(events,
                rs.getObject("previous_day", LocalDate.class), rs.getObject("next_day", LocalDate.class)));
    }

    private static String matchingEvents(String period, EventSearchFilter filter) {
        String meters = filter.hasCenter() ? "nearby.meters" : "CAST(NULL AS double precision)";
        String sql = " FROM (SELECT id, title, start_date, end_date, fee, " + CATEGORY + " AS category, "
                + meters + " AS meters FROM events";
        if (filter.hasCenter()) {
            sql += """
                     JOIN venue_catalog.nearby_event_points(:lon, :lat, :radius) nearby ON nearby.event_id = events.id
                    """;
        }
        sql += " WHERE (" + period + ")";
        if (filter.category() != null) sql += " AND " + CATEGORY + " = :category";
        if (filter.fee() != EventSearchFilter.Fee.ALL) sql += " AND fee = :fee";
        return sql + ") matched";
    }

    private static MapSqlParameterSource parameters(LocalDate first, LocalDate last, EventSearchFilter filter) {
        return new MapSqlParameterSource("first", first).addValue("last", last)
                .addValue("category", filter.category()).addValue("fee", filter.fee().name())
                .addValue("lat", filter.latitude()).addValue("lon", filter.longitude()).addValue("radius", filter.radiusMeters());
    }
}
