package kr.spotly.maintenance;

import java.io.PrintStream;
import java.time.LocalDate;
import java.util.List;
import javax.sql.DataSource;
import kr.spotly.collector.seoul.SeoulCultureClient;
import kr.spotly.collector.seoul.SeoulCultureImportService;
import kr.spotly.collector.seoul.SeoulCultureWindow;
import kr.spotly.event.repository.SeoulCultureImportStore;
import kr.spotly.event.service.EventDetailCache;
import kr.spotly.persistence.EventDatabaseMigrations;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** 운영자가 명시적으로 실행하는 단발성 수집. 방문자용 웹 앱에는 수집 경로를 열지 않는다. */
public final class CollectSeoulCulture {
    private CollectSeoulCulture() {}

    public static void main(String[] args) {
        var options = List.of(args);
        if (options.stream().anyMatch(arg -> arg.equals("--api-http") || arg.startsWith("--api-http="))) {
            throw new IllegalArgumentException("인증키를 HTTP로 보내는 옵션은 종료했습니다. "
                    + "--api-http를 빼고 공개 JSON으로 수집하세요.");
        }
        try (var context = new AnnotationConfigApplicationContext()) {
            var env = context.getEnvironment();
            var db = new DriverManagerDataSource(env.getRequiredProperty("SPOTLY_EVENT_DB_URL"),
                    env.getRequiredProperty("SPOTLY_EVENT_DB_USERNAME"),
                    env.getRequiredProperty("SPOTLY_EVENT_DB_PASSWORD"));
            context.registerBean(DataSource.class, () -> db);
            context.register(EventDetailCache.class, SeoulCultureClient.class, SeoulCultureImportStore.class,
                    SeoulCultureImportService.class);
            context.refresh();
            EventDatabaseMigrations.migrate(db, false);
            run(options, context.getBean(SeoulCultureImportService.class),
                    context.getBean(SeoulCultureImportStore.class), System.out);
        }
    }

    static void run(List<String> options, SeoulCultureImportService service, SeoulCultureImportStore store,
                    PrintStream out) {
        String mode = options.isEmpty() ? "" : options.getFirst();
        if ("--list-held".equals(mode) && options.size() == 2) {
            var held = store.heldItems(Long.parseLong(options.get(1)));
            out.printf("서울시 수집 실행 %s · 보류 %d건%n", options.get(1), held.size());
            held.forEach(item -> printItem(item, out));
            return;
        }
        SeoulCultureImportStore.Result result;
        if ("--retry-held".equals(mode) && options.size() >= 3) {
            result = service.retryHeld(Long.parseLong(options.get(1)), options.subList(2, options.size()));
            store.items(result.runId()).forEach(item -> printItem(item, out));
        } else if (options.equals(List.of("--next-30-days"))) {
            LocalDate start = LocalDate.now(SeoulCultureWindow.SEOUL);
            out.printf("%s ~ %s · 서울시 문화행사 공식 공개 JSON%n", start, start.plusDays(29));
            result = service.collectWindow(start);
        } else if (!mode.startsWith("--") && (options.isEmpty() || options.size() == 2 || options.size() == 3)) {
            int first = options.isEmpty() ? 1 : Integer.parseInt(options.get(0));
            int last = options.isEmpty() ? 5 : Integer.parseInt(options.get(1));
            int pageSize = options.size() == 3 ? Integer.parseInt(options.get(2)) : 5;
            result = service.collect(first, last, pageSize);
        } else {
            throw new IllegalArgumentException("사용법: [시작 끝 [페이지크기]] | --next-30-days | "
                    + "--list-held 실행번호 | --retry-held 실행번호 cultcode [cultcode …]");
        }
        out.printf("실행 %d · %s · 신규 %d · 변경 %d · 동일 %d · 보류 %d%n",
                result.runId(), result.status(), result.inserted(), result.updated(), result.unchanged(), result.rejected());
        if (!"SUCCEEDED".equals(result.status())) {
            throw new IllegalStateException("보류 이력은 --list-held " + result.runId()
                    + " 로 조회하세요. 실행 내 재시작 위치 " + result.retryFrom());
        }
    }

    private static void printItem(SeoulCultureImportStore.Item item, PrintStream out) {
        String key = item.sourceKey() == null ? "원문 번호 없음 · 개별 재시도 불가" : "cultcode " + item.sourceKey();
        String detail = item.eventId() == null ? item.reason() : "행사 ID " + item.eventId();
        out.printf("행 %d · %s · %s · %s%n", item.rowIndex(), key, item.outcome(), detail);
    }
}
