package kr.spotly.event.repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import javax.sql.DataSource;
import kr.spotly.collector.seoul.SeoulCulturePage;
import kr.spotly.collector.seoul.SeoulCulturePage.Event;
import kr.spotly.collector.seoul.SeoulCulturePage.Poster;
import kr.spotly.collector.seoul.SeoulCulturePage.RejectedRow;
import kr.spotly.event.service.EventDetailCache;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/** 서울 행사 원본을 PostgreSQL 행사 카탈로그에 반영하고 같은 트랜잭션에 처리 이력을 보존한다. */
public class SeoulCultureImportStore {
    public record Result(long runId, String status, int inserted, int updated, int unchanged,
                         int rejected, Integer retryFrom) {}
    public record Item(int rowIndex, String sourceKey, String outcome, Long eventId, String reason) {}
    private record Snapshot(long eventId, String json) {}
    private record Cursor(int first, int last, int next, String status) {}

    private final JdbcTemplate db;
    private final NamedParameterJdbcTemplate named;
    private final TransactionTemplate transaction;
    private final VenueCoordinateStore locations;
    private final EventDetailCache detailCache;

    public SeoulCultureImportStore(DataSource postgres, EventDetailCache detailCache) {
        db = new JdbcTemplate(postgres);
        named = new NamedParameterJdbcTemplate(db);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(postgres));
        locations = new VenueCoordinateStore(db);
        this.detailCache = detailCache;
    }

    /** 건수만 확인할 때는 조회만 한다. 반영할 때는 출처와 행사를 잠그고 같은 트랜잭션에서 다시 대조한다. */
    public int backfillCatalogPosters(Map<String, Poster> catalog, OptionalInt expectedCount) {
        return transaction.execute(tx -> {
            var verified = new TreeMap<String, String>();
            String missing = """
                    SELECT s.source_key, s.original_url, e.title
                    FROM events e JOIN event_sources s ON s.event_id=e.id
                    WHERE s.provider=? AND (e.image_url IS NULL OR e.image_url ~ '^[[:space:]]*$')
                      AND NOT EXISTS (SELECT FROM event_sources other WHERE other.event_id=e.id
                                      AND other.provider=s.provider AND other.source_key<>s.source_key)
                    ORDER BY s.source_key
                    """;
            db.query(missing + (expectedCount.isPresent() ? " FOR UPDATE OF e,s" : ""), (RowCallbackHandler) rs -> {
                String key = rs.getString("source_key");
                Poster poster = catalog.get(key);
                if (poster != null && poster.matchesSource(key, rs.getString("title"), rs.getString("original_url"))) {
                    verified.put(key, poster.imageUrl());
                }
            }, SeoulCulturePage.PROVIDER);
            if (expectedCount.isEmpty()) return verified.size();
            if (expectedCount.getAsInt() != verified.size() || backfillPosters(verified) != verified.size()) {
                throw new IllegalStateException("포스터 보완 대상이 달라졌습니다. 예상 건수를 다시 확인하세요.");
            }
            return verified.size();
        });
    }

    /** 출처를 대조한 입력으로 비어 있는 포스터만 채운다. 수집·좌표 검수 이력은 다시 만들지 않는다. */
    public int backfillPosters(Map<String, String> posters) {
        if (posters == null || posters.isEmpty()) return 0;
        var official = new TreeMap<String, String>();
        posters.forEach((key, image) -> {
            String address = SeoulCulturePage.officialPoster(image);
            if (key != null && key.matches("[0-9]{1,191}") && address != null) official.put(key, address);
        });
        if (official.isEmpty()) return 0;
        return transaction.execute(tx -> {
            int changed = 0;
            for (var entry : official.entrySet()) {
                List<Long> ids = db.queryForList("""
                        UPDATE events e SET image_url=?
                        FROM event_sources s
                        WHERE s.event_id=e.id AND s.provider=? AND s.source_key=?
                          AND (e.image_url IS NULL OR e.image_url ~ '^[[:space:]]*$')
                        RETURNING e.id
                        """, Long.class, entry.getValue(), SeoulCulturePage.PROVIDER, entry.getKey());
                ids.forEach(detailCache::evictAfterCommit);
                changed += ids.size();
            }
            return changed;
        });
    }

    public long start(int firstIndex, int lastIndex) {
        return db.queryForObject("""
                INSERT INTO event_import_runs(provider,first_index,last_index,next_index,retry_from)
                VALUES (?,?,?,?,?) RETURNING id
                """, Long.class, SeoulCulturePage.PROVIDER, firstIndex, lastIndex, firstIndex, firstIndex);
    }

    /** 한 실행은 같은 PostgreSQL 세션을 쓴다. 외부 응답을 기다릴 때도 행별 트랜잭션은 닫혀 있다. */
    public Result collect(int first, int last, BiConsumer<SeoulCultureImportStore, Long> collectPages) {
        return collect(first, last, null, collectPages);
    }

    public Result collect(int first, int last, Long retryOfRun, BiConsumer<SeoulCultureImportStore, Long> collectPages) {
        return db.execute((ConnectionCallback<Result>) connection -> {
            var session = new SeoulCultureImportStore(new SingleConnectionDataSource(connection, true), detailCache);
            session.closeInterruptedRuns();
            if (retryOfRun != null && "RUNNING".equals(session.runStatus(retryOfRun))) {
                throw new IllegalStateException("아직 종료되지 않은 수집 실행입니다.");
            }
            // 실행이 다른 세션에 보이기 전에 잠금을 잡는다. JVM 종료나 연결 단절 시 PostgreSQL이 해제한다.
            long run = session.db.queryForObject("""
                    WITH created AS (
                        INSERT INTO event_import_runs(provider,first_index,last_index,next_index,retry_from,session_managed,retry_of_run_id)
                        VALUES (?,?,?,?,?,true,?) RETURNING id
                    )
                    SELECT id, pg_advisory_lock(-id) FROM created
                    """, (rs, row) -> rs.getLong(1), SeoulCulturePage.PROVIDER, first, last, first, first, retryOfRun);
            try {
                collectPages.accept(session, run);
                return session.finish(run);
            } finally {
                session.db.queryForObject("SELECT pg_advisory_unlock(?)", Boolean.class, -run);
            }
        });
    }

    private String runStatus(long runId) {
        var statuses = db.queryForList("SELECT status FROM event_import_runs WHERE id=? AND provider=?",
                String.class, runId, SeoulCulturePage.PROVIDER);
        if (statuses.isEmpty()) throw new IllegalArgumentException("해당 서울시 수집 실행을 찾을 수 없습니다.");
        return statuses.getFirst();
    }

    public List<Item> heldItems(long runId) {
        return items(runId, true);
    }

    public List<Item> items(long runId) {
        return items(runId, false);
    }

    private List<Item> items(long runId, boolean heldOnly) {
        runStatus(runId);
        String sql = "SELECT row_index,source_key,outcome,event_id,reason FROM event_import_items WHERE run_id=?"
                + (heldOnly ? " AND outcome='REJECTED'" : "") + " ORDER BY row_index";
        return db.query(sql, (rs, i) -> new Item(rs.getInt(1), rs.getString(2), rs.getString(3),
                rs.getObject(4, Long.class), rs.getString(5)), runId);
    }

    private void closeInterruptedRuns() {
        // 마지막 행까지 썼지만 종료 기록이 없으면 유효한 첫 위치부터 다시 대조한다.
        db.update("""
                WITH abandoned AS MATERIALIZED (
                    SELECT id FROM event_import_runs
                    WHERE provider=? AND session_managed AND status='RUNNING'
                      AND pg_try_advisory_xact_lock(-id)
                    FOR UPDATE SKIP LOCKED
                )
                UPDATE event_import_runs r
                SET status='INTERRUPTED', finished_at=clock_timestamp(),
                    failure_reason=COALESCE(failure_reason,'수집 세션 종료 후 다음 실행에서 중단 확인'),
                    retry_from=CASE WHEN retry_from BETWEEN first_index AND last_index THEN retry_from ELSE first_index END
                FROM abandoned a WHERE r.id=a.id
                """, SeoulCulturePage.PROVIDER);
    }

    public void savePage(long runId, int firstIndex, SeoulCulturePage page) {
        var rejected = new HashMap<Integer, RejectedRow>();
        for (var row : page.rejected()) {
            rejected.put(row.rowNumber(), row);
        }
        var accepted = page.events().iterator();
        int rows = page.events().size() + page.rejected().size();
        for (int offset = 0; offset < rows; offset++) {
            int index = Math.addExact(firstIndex, offset);
            RejectedRow held = rejected.get(offset + 1);
            Event event = held == null ? accepted.next() : null;
            try {
                transaction.executeWithoutResult(tx -> saveRow(runId, index, event, held));
            } catch (DataIntegrityViolationException invalid) {
                // 길이·범위 위반으로 실패한 행의 트랜잭션은 이미 롤백됐다.
                if (event == null) {
                    throw invalid;
                }
                var failure = new RejectedRow(offset + 1, event.sourceKey(), "행사 DB 입력 제약 위반");
                transaction.executeWithoutResult(tx -> saveRow(runId, index, event, failure));
            }
        }
    }

    private void saveRow(long runId, int index, Event event, RejectedRow held) {
        Cursor cursor = lockRun(runId);
        if (!cursor.status().equals("RUNNING") || index < cursor.first() || index > cursor.last()
                || index > cursor.next()) {
            throw new IllegalStateException("수집 실행 상태와 원본 행 위치가 일치하지 않습니다.");
        }
        if (index < cursor.next()) {
            return; // 이미 커밋한 위치를 포함한 페이지 재전송
        }
        if (held == null) {
            upsert(runId, index, event);
        } else {
            var notice = held.notice();
            db.update("""
                    INSERT INTO event_import_items(run_id,row_index,source_key,outcome,reason,notice_title,notice_venue,notice_url)
                    VALUES (?,?,?,'REJECTED',?,?,?,?)
                    """, runId, index, held.sourceKey(), held.reason(), notice == null ? null : notice.title(),
                    notice == null ? null : notice.venue(), notice == null ? null : notice.originalUrl().toString());
        }
        int next = Math.incrementExact(index);
        db.update("""
                UPDATE event_import_runs SET next_index=?,
                    retry_from=CASE WHEN retry_from=? THEN ? ELSE retry_from END WHERE id=?
                """, next, index, held == null ? next : index, runId);
    }

    private Cursor lockRun(long runId) {
        return db.queryForObject("""
                SELECT first_index,last_index,next_index,status FROM event_import_runs WHERE id=? FOR UPDATE
                """, (rs, row) -> new Cursor(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getString(4)), runId);
    }

    private void upsert(long runId, int index, Event event) {
        // 아직 출처 행이 없는 첫 수집도 같은 키를 쓰는 다른 실행과 직렬화한다.
        db.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
                (rs, row) -> 0, SeoulCulturePage.PROVIDER + "/" + event.sourceKey());
        Snapshot before = snapshot(event.sourceKey());
        var parameters = new MapSqlParameterSource()
                .addValue("title", event.title()).addValue("start", event.startDate()).addValue("end", event.endDate())
                .addValue("district", event.district()).addValue("venue", event.venue())
                .addValue("category", event.category()).addValue("schedule", event.scheduleText())
                .addValue("fee", event.fee().name()).addValue("feeText", event.feeText());
        long id;
        if (before == null) {
            id = named.queryForObject("""
                    INSERT INTO events(title,start_date,end_date,district,venue,category,schedule_text,
                                       fee,fee_text)
                    VALUES (:title,:start,:end,:district,:venue,:category,:schedule,:fee,:feeText)
                    RETURNING id
                    """, parameters, Long.class);
            db.update("""
                    INSERT INTO event_sources(event_id,provider,source_key,original_url,last_seen_at)
                    VALUES (?,?,?,?,clock_timestamp())
                    """, id, SeoulCulturePage.PROVIDER, event.sourceKey(), event.originalUrl().toString());
        } else {
            id = before.eventId();
            parameters.addValue("id", id);
            named.update("""
                    UPDATE events SET title=:title,start_date=:start,end_date=:end,district=:district,
                        venue=:venue,category=:category,schedule_text=:schedule,fee=:fee,fee_text=:feeText WHERE id=:id
                    """, parameters);
            db.update("""
                    UPDATE event_sources SET original_url=?, last_seen_at=clock_timestamp()
                    WHERE provider=? AND source_key=?
                    """, event.originalUrl().toString(), SeoulCulturePage.PROVIDER, event.sourceKey());
        }

        db.update("UPDATE events SET image_url=?,organizer_url=?,booking_url=?,free_entry=? WHERE id=?",
                event.imageUrl(), event.organizerUrl(), event.bookingUrl(), event.freeEntry(), id);
        locations.record(id, SeoulCulturePage.PROVIDER, event.sourceKey(), event.venue(), event.coordinates());
        Snapshot after = snapshot(event.sourceKey());
        boolean unchanged = before != null && before.json().equals(after.json());
        String outcome = before == null ? "INSERTED" : unchanged ? "UNCHANGED" : "UPDATED";
        db.update("""
                INSERT INTO event_import_items(run_id,row_index,source_key,event_id,outcome,before_data,after_data)
                VALUES (?,?,?,?,?,CAST(? AS jsonb),CAST(? AS jsonb))
                """, runId, index, event.sourceKey(), after.eventId(), outcome,
                before == null || unchanged ? null : before.json(), unchanged ? null : after.json());
        if (!unchanged) {
            detailCache.evictAfterCommit(after.eventId());
        }
    }

    private Snapshot snapshot(String sourceKey) {
        List<Snapshot> rows = db.query("""
                SELECT e.id, (to_jsonb(e) || jsonb_build_object('original_url',s.original_url))::text
                FROM event_sources s JOIN events e ON e.id=s.event_id
                WHERE s.provider=? AND s.source_key=?
                """, (rs, row) -> new Snapshot(rs.getLong(1), rs.getString(2)),
                SeoulCulturePage.PROVIDER, sourceKey);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public void failPage(long runId, int firstIndex, String reason) {
        int updated = db.update("""
                UPDATE event_import_runs SET failure_index=?, failure_reason=?,
                    retry_from=LEAST(retry_from,?) WHERE id=? AND status='RUNNING'
                """, firstIndex, reason, firstIndex, runId);
        if (updated != 1) {
            throw new IllegalStateException("페이지 실패를 기록할 진행 중 수집이 없습니다.");
        }
    }

    public Result finish(long runId) {
        return transaction.execute(tx -> {
            if (lockRun(runId).status().equals("INTERRUPTED")) {
                throw new IllegalStateException("중단된 수집은 새 실행으로 다시 시작하세요.");
            }
            return db.queryForObject("""
                    WITH counts AS (
                        SELECT COUNT(*) FILTER (WHERE outcome='INSERTED') AS inserted,
                               COUNT(*) FILTER (WHERE outcome='UPDATED') AS updated,
                               COUNT(*) FILTER (WHERE outcome='UNCHANGED') AS unchanged,
                               COUNT(*) FILTER (WHERE outcome='REJECTED') AS rejected
                        FROM event_import_items WHERE run_id=?
                    ), summary AS (
                        SELECT counts.*,
                          CASE WHEN failure_index IS NULL AND rejected=0 THEN 'SUCCEEDED'
                               WHEN inserted+updated+unchanged=0 THEN 'FAILED' ELSE 'PARTIAL' END AS result
                        FROM counts JOIN event_import_runs r ON r.id=?
                    )
                    UPDATE event_import_runs r SET status=s.result,
                        finished_at=COALESCE(r.finished_at,clock_timestamp()),
                        retry_from=CASE WHEN s.result='SUCCEEDED' THEN NULL ELSE r.retry_from END
                    FROM summary s WHERE r.id=?
                    RETURNING r.status,s.inserted,s.updated,s.unchanged,s.rejected,r.retry_from
                    """, (rs, row) -> new Result(runId, rs.getString(1), rs.getInt(2), rs.getInt(3),
                            rs.getInt(4), rs.getInt(5), rs.getObject(6, Integer.class)), runId, runId, runId);
        });
    }
}
