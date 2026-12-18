package kr.spotly.collector.seoul;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

public final class InspectSeoulCulturePage {
    private InspectSeoulCulturePage() {}

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            throw new IllegalArgumentException("응답 JSON 파일과 확인된 원문 URL 목록 파일을 지정하세요");
        }
        var response = new ObjectMapper().readTree(Path.of(args[0]).toFile());
        try (var lines = Files.lines(Path.of(args[1]))) {
            var verified = lines.map(String::strip).filter(line -> !line.isEmpty())
                    .map(URI::create).collect(Collectors.toSet());
            var page = SeoulCulturePage.from(response, verified);
            String total = page.totalCount() == null ? "미제공" : page.totalCount() + "건";
            System.out.printf("공급처 전체 %s · 이 페이지 변환 %d건 · 보류 %d건%n",
                    total, page.events().size(), page.rejected().size());
            page.events().forEach(event -> System.out.printf("%s  %s ~ %s  %s%n",
                    event.sourceKey(), event.startDate(), event.endDate(), event.district()));
            page.rejected().forEach(row -> System.out.printf("%d번째 행 보류 · %s%n",
                    row.rowNumber(), row.reason()));
        }
    }
}
