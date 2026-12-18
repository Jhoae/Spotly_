package kr.spotly.event.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

/** WGS84 도 단위 입력의 필드·값을 보존하고, 정상 범위·축 순서만 기계적으로 검수한다. */
public record CoordinateReading(String rawJson, Double latitude, Double longitude, String reason) {
    public static CoordinateReading from(String latField, JsonNode latValue, String lonField, JsonNode lonValue) {
        var raw = JsonNodeFactory.instance.objectNode();
        if (latValue != null) raw.set(latField, latValue);
        if (lonValue != null) raw.set(lonField, lonValue);
        String json = raw.toString();
        if (missing(latValue) || missing(lonValue)) return held(json, "MISSING");
        double lat = number(latValue);
        double lon = number(lonValue);
        if (!Double.isFinite(lat) || !Double.isFinite(lon)) return held(json, "INVALID_NUMBER");
        if (Math.abs(lat) > 90 && Math.abs(lat) <= 180 && Math.abs(lon) <= 90) {
            return held(json, "POSSIBLE_AXIS_SWAP");
        }
        if (Math.abs(lat) > 90 || Math.abs(lon) > 180) return held(json, "OUT_OF_RANGE");
        return new CoordinateReading(json, lat, lon, "WGS84_RANGE_OK");
    }

    private static boolean missing(JsonNode value) {
        return value == null || value.isNull() || (value.isTextual() && value.textValue().isBlank());
    }

    private static double number(JsonNode value) {
        if (value.isNumber()) return value.doubleValue();
        if (!value.isTextual()) return Double.NaN;
        try {
            return new java.math.BigDecimal(value.textValue().strip()).doubleValue();
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private static CoordinateReading held(String json, String reason) {
        return new CoordinateReading(json, null, null, reason);
    }

    public boolean accepted() {
        return latitude != null;
    }
}
