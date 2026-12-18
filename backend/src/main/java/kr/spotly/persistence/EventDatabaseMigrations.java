package kr.spotly.persistence;

import java.util.Arrays;
import java.util.Map;
import javax.sql.DataSource;
import kr.spotly.persistence.migration.V2__import_legacy_events;
import org.flywaydb.core.Flyway;

public final class EventDatabaseMigrations {
    private EventDatabaseMigrations() {}

    public static void migrate(DataSource postgres, boolean seedFixture) {
        var configuration = Flyway.configure()
                .dataSource(postgres)
                .locations("classpath:db/event")
                .placeholders(Map.of("seedFixture", Boolean.toString(seedFixture)));
        var flyway = configuration.load();

        // 예전 JDBC V2의 성공 이력이 있는 카탈로그에서만 해당 버전을 검증한다.
        var historicalImport = new V2__import_legacy_events();
        boolean alreadyImported = Arrays.stream(flyway.info().applied()).anyMatch(migration ->
                historicalImport.getVersion().equals(migration.getVersion())
                        && historicalImport.getType().equals(migration.getType())
                        && historicalImport.getClass().getName().equals(migration.getScript()));
        if (alreadyImported) {
            flyway = configuration.javaMigrations(historicalImport).load();
        }
        flyway.migrate();
    }
}
