package kr.spotly.collector.seoul;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import kr.spotly.event.repository.SeoulCultureImportStore;
import lombok.RequiredArgsConstructor;
import org.springframework.web.client.RestClientException;

@RequiredArgsConstructor
public class SeoulCultureImportService {
    private final SeoulCultureClient client;
    private final SeoulCultureImportStore store;

    public SeoulCultureImportStore.Result collectWindow(LocalDate start) {
        SeoulCultureWindow window;
        try {
            window = client.window(start);
        } catch (RuntimeException unavailable) {
            // 목록이 완성되기 전에는 저장할 행 번호가 정해지지 않는다.
            store.collect(1, 1, (session, run) -> session.failPage(run, 1, "서울시 30일 수집 목록 조회 실패"));
            throw unavailable;
        }
        var rows = window.rows();
        return store.collect(1, Math.max(1, rows.size()), (session, run) -> {
            var page = SeoulCulturePage.parseRows(rows, rows.size(), client);
            session.savePage(run, 1, page);
        });
    }

    public SeoulCultureImportStore.Result retryHeld(long previousRun, List<String> requestedKeys) {
        List<String> keys = requestedKeys.stream().distinct().toList();
        if (keys.isEmpty() || keys.stream().anyMatch(key -> key == null || !key.matches("[0-9]{1,191}"))) {
            throw new IllegalArgumentException("재수집할 cultcode를 한 개 이상 지정하세요.");
        }
        var eligible = new HashSet<String>();
        for (var item : store.heldItems(previousRun)) {
            eligible.add(item.sourceKey());
        }
        if (!eligible.containsAll(keys)) throw new IllegalArgumentException("지정한 실행에서 보류된 cultcode만 재수집할 수 있습니다.");

        return store.collect(1, keys.size(), previousRun, (session, run) -> {
            SeoulCulturePage page;
            try {
                page = client.fetchHeld(keys);
            } catch (RestClientException | IllegalArgumentException | IllegalStateException unavailable) {
                var rejected = new ArrayList<SeoulCulturePage.RejectedRow>();
                for (int i = 0; i < keys.size(); i++) {
                    rejected.add(new SeoulCulturePage.RejectedRow(i + 1, keys.get(i), "재수집 목록 조회 실패"));
                }
                page = new SeoulCulturePage(keys.size(), List.of(), rejected);
            }
            session.savePage(run, 1, page);
        });
    }

    public SeoulCultureImportStore.Result collect(int first, int last, int pageSize) {
        if (first < 1 || last < first || last > 5 || pageSize < 1 || pageSize > 5) {
            throw new IllegalArgumentException("공개 표본은 1~5 범위입니다. 페이지 크기는 1~5로 지정하세요.");
        }

        return store.collect(first, last, (session, run) -> collectPages(session, run, first, last, pageSize));
    }

    private void collectPages(SeoulCultureImportStore session, long run, int first, int last, int pageSize) {
        for (int start = first; start <= last; start += pageSize) {
            int end = Math.min(start + pageSize - 1, last);
            SeoulCulturePage page;
            try {
                // 외부 서버 응답을 기다리는 동안 DB 트랜잭션을 열어두지 않는다.
                page = client.fetch(start, end);
                if (page.totalCount() != null) {
                    int expected = Math.max(0, Math.min(end, page.totalCount()) - start + 1);
                    if (page.events().size() + page.rejected().size() != expected) {
                        throw new IllegalStateException("서울시 응답의 요청 범위와 행 수 불일치");
                    }
                }
            } catch (RuntimeException unavailable) {
                session.failPage(run, start, unavailable.getMessage());
                break;
            }
            session.savePage(run, start, page);
            if (page.totalCount() == null || end >= page.totalCount()) {
                break;
            }
        }
    }
}
