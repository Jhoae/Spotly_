package kr.spotly.event.dto;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record EventSearchFilter(String category, Fee fee, Double latitude, Double longitude, Integer radiusMeters) {
    public enum Fee { ALL, FREE, PAID }

    public EventSearchFilter {
        category = category == null || category.isBlank() ? null : category.strip();
        fee = fee == null ? Fee.ALL : fee;
    }

    public boolean hasCenter() {
        return latitude != null;
    }

    public boolean isUnfiltered() {
        return !hasCenter() && category == null && fee == Fee.ALL;
    }

    public void validateLocation(boolean required) {
        if (!required && latitude == null && longitude == null && radiusMeters == null) return;
        if (latitude == null || !Double.isFinite(latitude) || Math.abs(latitude) > 90
                || longitude == null || !Double.isFinite(longitude) || Math.abs(longitude) > 180
                || radiusMeters == null || radiusMeters < 1 || radiusMeters > 5000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "위도·경도와 반경(1~5,000m)을 함께 지정해 주세요.");
        }
    }
}
