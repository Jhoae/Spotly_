package kr.spotly.collector.seoul;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.function.Consumer;

/** 서울 날짜 기준으로 오늘부터 30일과 기간이 겹치는 원본 행만 상세 대조에 넘긴다. */
public final class SeoulCultureWindow {
    public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final LocalDate start;
    private final LocalDate end;
    private final ArrayNode selected = JsonNodeFactory.instance.arrayNode();

    public SeoulCultureWindow(LocalDate start) {
        this.start = start;
        this.end = start.plusDays(29);
    }

    void add(JsonNode row) {
        try {
            var first = SeoulCulturePage.date(row, "STRTDATE");
            var last = SeoulCulturePage.date(row, "END_DATE");
            if ((first.isBefore(start) && last.isBefore(start)) || (first.isAfter(end) && last.isAfter(end))) {
                return;
            }
        } catch (IllegalArgumentException invalidDate) {
            // 기간을 판별할 수 없는 행도 기존 수집기의 보류 이력에 남긴다.
        }
        selected.add(row);
    }

    void addExport(JsonNode export) {
        forEachExportRow(export, this::add);
    }

    static void forEachExportRow(JsonNode export, Consumer<JsonNode> visit) {
        if (export == null || !export.path("DESCRIPTION").has("HMPG_ADDR") || !export.path("DATA").isArray()) {
            throw new IllegalArgumentException("서울시 OA-15486 공개 JSON 형식을 확인하세요.");
        }
        for (var entry : export.get("DATA")) {
            ObjectNode row = JsonNodeFactory.instance.objectNode();
            entry.properties().forEach(field -> {
                String name = field.getKey().toUpperCase(Locale.ROOT);
                var value = field.getValue();
                if ((name.equals("STRTDATE") || name.equals("END_DATE")) && value.isIntegralNumber()) {
                    var local = Instant.ofEpochMilli(value.longValue()).atZone(SEOUL).toLocalDateTime();
                    row.put(name, local.toString());
                } else {
                    row.set(name, value);
                }
            });
            visit.accept(row);
        }
    }

    ArrayNode rows() {
        return selected;
    }
}
