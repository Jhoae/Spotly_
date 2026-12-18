package kr.spotly.maintenance;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.OptionalInt;
import javax.sql.DataSource;
import kr.spotly.collector.seoul.SeoulCulturePage;
import kr.spotly.event.repository.SeoulCultureImportStore;
import kr.spotly.event.service.EventDetailCache;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** 로컬 서울시 행사 DB 전용. 방문자 API와 기동 시 마이그레이션에는 연결하지 않는다. */
public final class BackfillSeoulPosters {
    private BackfillSeoulPosters() {}

    public static void main(String[] args) throws IOException {
        if (args.length != 1 && !(args.length == 3 && "--apply".equals(args[1]) && args[2].matches("[0-9]+"))) {
            throw new IllegalArgumentException("사용법: 공개목록.json [--apply 확인한건수]");
        }
        var expected = args.length == 1 ? OptionalInt.empty() : OptionalInt.of(Integer.parseInt(args[2]));
        var export = new ObjectMapper().readTree(Path.of(args[0]).toFile());
        var catalog = SeoulCulturePage.postersFromExport(export);
        try (var context = new AnnotationConfigApplicationContext()) {
            var env = context.getEnvironment();
            String url = env.getRequiredProperty("SPOTLY_EVENT_DB_URL");
            if (!url.matches("jdbc:postgresql://127[.]0[.]0[.]1:[0-9]{1,5}/spotly_step17")) {
                throw new IllegalArgumentException("로컬 서울시 행사 DB를 확인하세요.");
            }
            var db = new DriverManagerDataSource(url, env.getRequiredProperty("SPOTLY_EVENT_DB_USERNAME"),
                    env.getRequiredProperty("SPOTLY_EVENT_DB_PASSWORD"));
            context.registerBean(DataSource.class, () -> db);
            context.register(EventDetailCache.class, SeoulCultureImportStore.class);
            context.refresh();
            int count = context.getBean(SeoulCultureImportStore.class).backfillCatalogPosters(catalog, expected);
            System.out.printf("공식 목록 %d건 · 중복 제외 유효 포스터 %d건 · %s %d건%n",
                    export.path("DATA").size(), catalog.size(), expected.isPresent() ? "반영" : "보완 예정", count);
        }
    }
}
