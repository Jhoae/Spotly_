package kr.spotly.event.repository;

import java.util.UUID;
import javax.sql.DataSource;
import kr.spotly.event.dto.ManualEventInput;
import kr.spotly.event.service.EventDetailCache;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("event-admin & !public")
public class ManualEventRepository {
    private final NamedParameterJdbcTemplate db;
    private final VenueCoordinateStore locations;
    private final EventDetailCache detailCache;

    public ManualEventRepository(@Qualifier("eventDataSource") DataSource postgres, EventDetailCache detailCache) {
        var jdbc = new JdbcTemplate(postgres);
        this.db = new NamedParameterJdbcTemplate(jdbc);
        this.locations = new VenueCoordinateStore(jdbc);
        this.detailCache = detailCache;
    }

    public record Result(long eventId, boolean created) {}

    @Transactional("eventTransactionManager")
    public Result save(UUID sourceKey, ManualEventInput input, String operator) {
        var params = new MapSqlParameterSource()
                .addValue("key", sourceKey.toString()).addValue("operator", operator)
                .addValue("url", input.originalUrl().toASCIIString()).addValue("checked", input.checkedOn())
                .addValue("title", input.title()).addValue("start", input.startDate()).addValue("end", input.endDate())
                .addValue("venue", input.venue()).addValue("category", input.category())
                .addValue("fee", input.fee().name()).addValue("feeText", input.feeText());

        // 아직 출처 행이 없는 첫 등록도 같은 등록 번호를 쓴 재전송과 직렬화한다.
        db.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended('spotly_manual/' || :key, 0))",
                params, (rs, n) -> true);
        var ids = db.queryForList("SELECT event_id FROM event_sources WHERE provider='spotly_manual' AND source_key=:key",
                params, Long.class);
        long id;
        if (ids.isEmpty()) {
            id = db.queryForObject("""
                    INSERT INTO events(title,start_date,end_date,venue,category,fee,fee_text)
                    VALUES (:title,:start,:end,:venue,:category,:fee,:feeText) RETURNING id
                    """, params, Long.class);
            db.update("""
                    INSERT INTO event_sources(event_id,provider,source_key,original_url,checked_on,registered_by)
                    VALUES (:id,'spotly_manual',:key,:url,:checked,:operator)
                    """, params.addValue("id", id));
        } else {
            id = ids.getFirst();
            params.addValue("id", id);
            db.update("""
                    UPDATE events SET title=:title,start_date=:start,end_date=:end,venue=:venue,category=:category,
                        fee=:fee,fee_text=:feeText WHERE id=:id
                    """, params);
            db.update("""
                    UPDATE event_sources SET original_url=:url,checked_on=:checked
                    WHERE provider='spotly_manual' AND source_key=:key
                    """, params);
        }
        locations.record(id, "spotly_manual", sourceKey.toString(), input.venue(), input.coordinates());
        detailCache.evictAfterCommit(id);
        return new Result(id, ids.isEmpty());
    }
}
