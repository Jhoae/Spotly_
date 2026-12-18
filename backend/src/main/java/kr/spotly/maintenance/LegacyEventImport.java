package kr.spotly.maintenance;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Map;
import javax.sql.DataSource;
import kr.spotly.persistence.EventDatabaseMigrations;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** 관리자가 별도 프로세스로 실행하는 구버전 행사 이관. Spring 앱은 이 클래스를 호출하지 않는다. */
public final class LegacyEventImport {
    private LegacyEventImport() {}

    public static void main(String[] args) throws SQLException {
        run(args, System.getenv());
    }

    public static void run(String[] args, Map<String, String> environment) throws SQLException {
        if (args.length != 1 || !("public".equals(args[0]) || "fixture".equals(args[0]))) {
            throw new IllegalArgumentException("사용법: LegacyEventImport public|fixture");
        }
        boolean fixture = "fixture".equals(args[0]);
        var profiles = Arrays.stream(environment.getOrDefault("SPRING_PROFILES_ACTIVE", "").split(","))
                .map(String::trim).toList();
        if ((profiles.contains("public") && fixture)
                || (profiles.contains("fixture") && !profiles.contains("public") && !fixture)) {
            throw new IllegalArgumentException("이관 모드와 대상 앱 프로필이 다릅니다.");
        }

        DataSource mysql = dataSource(environment, "SPOTLY_DB", "jdbc:mysql:");
        DataSource postgres = dataSource(environment, "SPOTLY_EVENT_DB", "jdbc:postgresql:");
        try (var source = mysql.getConnection()) {
            source.setReadOnly(true);
            source.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            source.setAutoCommit(false);
            if (!fixture && scalar(source, """
                    SELECT count(*) FROM flyway_schema_history WHERE script = 'R__step02_events.sql' AND success
                    """) > 0) {
                throw new SQLException("MySQL 샘플 볼륨은 공개용 행사 DB에 가져올 수 없습니다.");
            }
            EventDatabaseMigrations.migrate(postgres, false);
            try (var target = postgres.getConnection()) {
                target.setAutoCommit(false);
                try {
                    String result = importSnapshot(source, target, fixture);
                    source.commit();
                    target.commit();
                    System.out.println(result);
                } catch (SQLException | RuntimeException failure) {
                    target.rollback();
                    throw failure;
                }
            }
        }
    }

    private static DataSource dataSource(Map<String, String> environment, String prefix, String scheme) {
        String url = environment.get(prefix + "_URL");
        String username = environment.get(prefix + "_USERNAME");
        String password = environment.get(prefix + "_PASSWORD");
        if (url == null || !url.startsWith(scheme) || username == null || password == null) {
            throw new IllegalArgumentException(prefix + "_URL, _USERNAME, _PASSWORD 연결 설정을 확인하세요.");
        }
        return new DriverManagerDataSource(url, username, password);
    }

    private static String importSnapshot(Connection source, Connection target, boolean fixture) throws SQLException {
        try (var sql = target.createStatement()) {
            sql.execute("SET LOCAL search_path TO public");
            // 쓰기와 두 이관 명령의 경합을 막고, 대상 확인부터 데이터·완료 기록 커밋까지 보호한다.
            sql.execute("LOCK TABLE events, event_sources IN SHARE ROW EXCLUSIVE MODE");
            if (scalar(target, """
                    SELECT count(*) FROM flyway_schema_history WHERE version='2' AND type='JDBC' AND success
                    """) > 0) {
                throw new SQLException("이전 버전이 이미 PostgreSQL 초기 이관을 마쳤습니다.");
            }
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS legacy_event_import (
                        singleton BOOLEAN PRIMARY KEY CHECK (singleton),
                        source_server TEXT NOT NULL, source_database TEXT NOT NULL,
                        fixture BOOLEAN NOT NULL,
                        completed_at TIMESTAMPTZ NOT NULL DEFAULT current_timestamp
                    )
                    """);
            String server;
            String database;
            try (var info = source.createStatement();
                 var identity = info.executeQuery("SELECT @@server_uuid, DATABASE()")) {
                identity.next();
                server = identity.getString(1);
                database = identity.getString(2);
            }
            try (var previous = sql.executeQuery("SELECT source_server, source_database, fixture FROM legacy_event_import")) {
                if (previous.next()) {
                    if (!server.equals(previous.getString(1)) || !database.equals(previous.getString(2))
                            || fixture != previous.getBoolean(3)) {
                        throw new SQLException("이미 다른 원본 또는 다른 모드로 이관한 PostgreSQL입니다.");
                    }
                    return "이 MySQL 원본의 이관은 이미 완료됐습니다.";
                }
            }
            if (scalar(target, "SELECT count(*) FROM events") != 0
                    || scalar(target, "SELECT count(*) FROM event_sources") != 0) {
                throw new SQLException("기존 행사가 있는 PostgreSQL에는 가져올 수 없습니다.");
            }
            if (scalar(target, "SELECT count(*) FROM events_id_seq WHERE is_called OR last_value <> 1") != 0) {
                throw new SQLException("행사 ID를 이미 사용한 PostgreSQL에는 가져올 수 없습니다.");
            }

            long events = copyRows(source, target, "SELECT id, title, start_date, end_date FROM events",
                    "INSERT INTO events (id, title, start_date, end_date) VALUES (?, ?, ?, ?)");
            long sources = copyRows(source, target, "SELECT event_id, provider, source_key, original_url FROM event_sources",
                    "INSERT INTO event_sources (event_id, provider, source_key, original_url) VALUES (?, ?, ?, ?)");
            long sourceNextId = scalar(source, """
                    SELECT /*+ SET_VAR(information_schema_stats_expiry=0) */ COALESCE(AUTO_INCREMENT, 1)
                    FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'events'
                    """);
            long nextId = Math.max(sourceNextId,
                    Math.addExact(scalar(target, "SELECT COALESCE(MAX(id), 0) FROM events"), 1));
            // RESTART는 데이터·완료 기록과 같은 트랜잭션에서 롤백된다.
            sql.execute("ALTER TABLE events ALTER COLUMN id RESTART WITH " + nextId);
            try (var completion = target.prepareStatement("""
                    INSERT INTO legacy_event_import (singleton, source_server, source_database, fixture) VALUES (true, ?, ?, ?)
                    """)) {
                completion.setString(1, server);
                completion.setString(2, database);
                completion.setBoolean(3, fixture);
                completion.executeUpdate();
            }
            return "행사 %d건, 출처 %d건을 이관했습니다. 다음 행사 ID는 %d입니다.".formatted(events, sources, nextId);
        }
    }

    private static long scalar(Connection connection, String sql) throws SQLException {
        try (var query = connection.createStatement(); var row = query.executeQuery(sql)) {
            if (!row.next()) throw new SQLException("이관에 필요한 원본 테이블 상태를 조회할 수 없습니다.");
            return row.getLong(1);
        }
    }

    private static long copyRows(Connection source, Connection target, String select, String insert) throws SQLException {
        try (var query = source.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
             var write = target.prepareStatement(insert)) {
            query.setFetchSize(Integer.MIN_VALUE); // Connector/J는 이 값에서 행을 스트리밍한다.
            long transferred = 0;
            try (var rows = query.executeQuery(select)) {
                var columns = rows.getMetaData();
                while (rows.next()) {
                    for (int i = 1; i <= columns.getColumnCount(); i++) {
                        Object value = columns.getColumnType(i) == Types.DATE
                                ? rows.getObject(i, LocalDate.class) : rows.getObject(i);
                        write.setObject(i, value);
                    }
                    write.addBatch();
                    if (++transferred % 500 == 0) {
                        write.executeBatch();
                    }
                }
                if (transferred % 500 != 0) write.executeBatch();
            }
            return transferred;
        }
    }
}
