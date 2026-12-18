package kr.spotly.event.dto;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record ManualEventInput(String title, LocalDate startDate, LocalDate endDate,
                              String venue, String category, Fee fee, String feeText,
                              JsonNode latitude, JsonNode longitude, URI originalUrl, LocalDate checkedOn) {
    public enum Fee { UNKNOWN, FREE, PAID }

    public ManualEventInput {
        title = title == null ? "" : title.strip();
        fee = fee == null ? Fee.UNKNOWN : fee;
    }

    public void validate(LocalDate today) {
        if (title.isEmpty() || title.length() > 255 || startDate == null || endDate == null
                || startDate.isAfter(endDate)) {
            throw invalid("행사 제목과 올바른 시작일·종료일이 필요합니다.");
        }
        if (originalUrl == null || originalUrl.getHost() == null || originalUrl.getRawUserInfo() != null
                || !("https".equalsIgnoreCase(originalUrl.getScheme()) || "http".equalsIgnoreCase(originalUrl.getScheme()))
                || originalUrl.toASCIIString().length() > 2048 || checkedOn == null || checkedOn.isAfter(today)) {
            throw invalid("공식 원문 웹 주소와 오늘까지의 확인일이 필요합니다.");
        }
    }

    public CoordinateReading coordinates() {
        return CoordinateReading.from("latitude", latitude, "longitude", longitude);
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
