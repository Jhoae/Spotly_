package kr.spotly.collector.seoul;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import kr.spotly.event.dto.CoordinateReading;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 서울 열린데이터광장 culturalEventInfo 응답 한 페이지. 원문 대조와 저장은 호출자가 담당한다. */
public record SeoulCulturePage(Integer totalCount, List<Event> events, List<RejectedRow> rejected) {
    public static final String PROVIDER = "seoul_culture";
    private static final String DETAIL_PATH = "/culture/culture/cultureEvent/view.do";

    public record Event(String sourceKey, URI originalUrl, String title, String district,
                        String venue, String category, LocalDate startDate, LocalDate endDate,
                        String scheduleText, Fee fee, String feeText, CoordinateReading coordinates,String imageUrl,String organizerUrl) {
        public Event(String key,URI url,String title,String district,String venue,String category,LocalDate start,LocalDate end,
                     String schedule,Fee fee,String feeText,CoordinateReading point) {
            this(key,url,title,district,venue,category,start,end,schedule,fee,feeText,point,null,null);
        }
        public String bookingUrl() {
            if (organizerUrl == null) return null;
            URI url = URI.create(organizerUrl);
            if (!"https".equalsIgnoreCase(url.getScheme())) return null;
            String host = url.getHost().toLowerCase(java.util.Locale.ROOT);
            String path = url.getPath();
            boolean product = switch (host) {
                case "tickets.interpark.com" -> path.matches("/goods/[0-9]+/?");
                case "ticketlink.co.kr", "www.ticketlink.co.kr" -> path.matches("/product/[0-9]+/?");
                case "ticket.yes24.com" -> path.matches("(?i)/Perf/[0-9]+/?");
                default -> false;
            };
            return product ? organizerUrl : null;
        }

        public boolean freeEntry() {
            return fee == Fee.FREE && feeText != null && feeText.strip().matches("(무료[ ·]*)?자유\\s*관람");
        }

        Event withoutConfirmedFee() {
            if (fee == Fee.UNKNOWN && feeText == null) return this;
            return new Event(sourceKey, originalUrl, title, district, venue, category, startDate, endDate,
                    scheduleText, Fee.UNKNOWN, null, coordinates, imageUrl, organizerUrl);
        }
    }
    public enum Fee { FREE, PAID, UNKNOWN }
    public record ScheduleNotice(URI originalUrl, String title, String venue) {}
    interface OfficialVerifier {
        Event verifyOfficialPage(Event event);
        default boolean verifyScheduleNotice(ScheduleNotice notice) { return false; }
    }
    private static class UnconfirmedPeriod extends IllegalArgumentException {
        UnconfirmedPeriod(String message) { super(message); }
    }
    public record RejectedRow(int rowNumber, String sourceKey, String reason, ScheduleNotice notice) {
        public RejectedRow(int rowNumber, String sourceKey, String reason) { this(rowNumber, sourceKey, reason, null); }
        public RejectedRow(int rowNumber, String reason) { this(rowNumber, null, reason); }
    }
    private record Candidate(int number, String key, URI original, JsonNode row) {
        void verify(OfficialVerifier verifier, List<Event> events, List<RejectedRow> rejected) {
            try {
                Event parsed = event(row, original, key);
                events.add(verifier.verifyOfficialPage(parsed));
            } catch (UnconfirmedPeriod date) {
                try {
                    var notice = new ScheduleNotice(original, required(row, "TITLE"), text(row, "PLACE"));
                    rejected.add(new RejectedRow(number, key, date.getMessage(),
                            verifier.verifyScheduleNotice(notice) ? notice : null));
                } catch (IllegalArgumentException unverified) {
                    rejected.add(new RejectedRow(number, key, date.getMessage() + " · " + unverified.getMessage()));
                }
            } catch (IllegalArgumentException invalid) {
                rejected.add(new RejectedRow(number, key, invalid.getMessage()));
            }
        }
    }

    public SeoulCulturePage {
        events = List.copyOf(events);
        rejected = rejected.stream().sorted(Comparator.comparingInt(RejectedRow::rowNumber)).toList();
    }

    /** verifiedOriginals에는 실제 행사 내용까지 대조한 서울문화포털 상세 주소만 전달한다. */
    public static SeoulCulturePage from(JsonNode response, Set<URI> verifiedOriginals) {
        return from(response, event -> {
            if (!verifiedOriginals.contains(event.originalUrl())) throw new IllegalArgumentException("공식 행사 원문 확인 필요");
            return event;
        });
    }

    static SeoulCulturePage from(JsonNode response, OfficialVerifier verifyOfficial) {
        if (response == null || !response.isObject()) {
            throw new IllegalArgumentException("서울시 API 응답 본문 필요");
        }
        JsonNode page = response.path("culturalEventInfo");
        JsonNode result = response.has("RESULT") ? response.path("RESULT") : page.path("RESULT");
        String code = result.path("CODE").asText();
        if ("INFO-200".equals(code)) {
            return new SeoulCulturePage(null, List.of(), List.of());
        }
        if (!"INFO-000".equals(code)) {
            throw new IllegalArgumentException("서울시 API 응답 오류 (" + code + ")");
        }
        JsonNode rows = page.path("row");
        JsonNode total = page.path("list_total_count");
        if (!rows.isArray() || !total.isIntegralNumber() || !total.canConvertToInt()
                || total.intValue() < rows.size()) {
            throw new IllegalArgumentException("서울시 API의 행 목록 또는 전체 건수가 잘못되었습니다");
        }

        return parseRows(rows, total.intValue(), verifyOfficial);
    }

    static SeoulCulturePage parseRows(JsonNode rows, int total, OfficialVerifier verifyOfficial) {
        var candidates = new ArrayList<Candidate>();
        var rejected = new ArrayList<RejectedRow>();
        var occurrences = new HashMap<String, Integer>();
        for (int index = 0; index < rows.size(); index++) {
            JsonNode row = rows.get(index);
            int number = index + 1;
            try {
                URI original = originalUrl(row);
                String key = sourceKey(original);
                occurrences.merge(key, 1, Integer::sum);
                candidates.add(new Candidate(number, key, original, row));
            } catch (IllegalArgumentException invalid) {
                rejected.add(new RejectedRow(number, invalid.getMessage()));
            }
        }

        var events = new ArrayList<Event>();
        for (Candidate candidate : candidates) {
            if (occurrences.get(candidate.key()) == 1) {
                candidate.verify(verifyOfficial, events, rejected);
            } else {
                rejected.add(new RejectedRow(candidate.number(), candidate.key(), "페이지에 같은 cultcode가 중복됨"));
            }
        }
        return new SeoulCulturePage(total, events, rejected);
    }

    /** 요청한 키 순서대로 결과를 하나씩 남긴다. 같은 번호가 두 번 나오면 어느 원문도 채택하지 않는다. */
    static SeoulCulturePage forHeldKeys(Map<String, List<JsonNode>> matches, OfficialVerifier verifyOfficial) {
        var events = new ArrayList<Event>();
        var rejected = new ArrayList<RejectedRow>();
        int index = 0;
        for (var entry : matches.entrySet()) {
            index++;
            String key = entry.getKey();
            var rows = entry.getValue();
            if (rows.size() == 1) {
                var row = rows.getFirst();
                new Candidate(index, key, originalUrl(row), row).verify(verifyOfficial, events, rejected);
            } else {
                String reason = rows.isEmpty() ? "현재 목록에 원문 번호 없음" : "현재 목록에 같은 cultcode가 중복됨";
                rejected.add(new RejectedRow(index, key, reason));
            }
        }
        return new SeoulCulturePage(matches.size(), events, rejected);
    }

    static String sourceKey(JsonNode row) {
        return sourceKey(originalUrl(row));
    }

    private static URI originalUrl(JsonNode row) {
        String address = required(row, "HMPG_ADDR");
        try {
            return URI.create(address);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("HMPG_ADDR 주소 형식 오류");
        }
    }

    static String sourceKey(URI url) {
        if (!"https".equalsIgnoreCase(url.getScheme())
                || !"culture.seoul.go.kr".equalsIgnoreCase(url.getRawAuthority())
                || !DETAIL_PATH.equals(url.getRawPath()) || url.getRawQuery() == null) {
            throw new IllegalArgumentException("서울문화포털 상세 주소 필요");
        }
        String key = null;
        for (String parameter : url.getRawQuery().split("&")) {
            if (parameter.startsWith("cultcode=")) {
                String value = parameter.substring("cultcode=".length());
                if (key != null || !value.matches("[0-9]{1,191}")) {
                    throw new IllegalArgumentException("cultcode 형식 또는 중복 확인 필요");
                }
                key = value;
            }
        }
        if (key == null) {
            throw new IllegalArgumentException("cultcode 누락");
        }
        return key;
    }

    private static Event event(JsonNode row, URI original, String key) {
        LocalDate start = date(row, "STRTDATE");
        LocalDate end = date(row, "END_DATE");
        if (end.isBefore(start)) {
            throw new UnconfirmedPeriod("종료일이 시작일보다 빠름");
        }
        String period = text(row, "DATE");
        if (period != null && !period.equals(start + "~" + end)) {
            throw new UnconfirmedPeriod("DATE와 시작일·종료일 불일치");
        }
        Fee fee = switch (row.path("IS_FREE").asText().strip()) {
            case "무료" -> Fee.FREE;
            case "유료" -> Fee.PAID;
            default -> Fee.UNKNOWN;
        };
        return new Event(key, original, required(row, "TITLE"), text(row, "GUNAME"),
                text(row, "PLACE"), text(row, "CODENAME"), start, end, text(row, "PRO_TIME"),
                fee, text(row, "USE_FEE"), CoordinateReading.from("LAT", row.get("LAT"), "LOT", row.get("LOT")),
                officialImage(row),webUrl(row,"ORG_LINK"));
    }

    public record Poster(String title, String imageUrl) {
        public boolean matchesSource(String key, String storedTitle, String originalUrl) {
            try {
                return title.equals(storedTitle) && key.equals(sourceKey(URI.create(originalUrl)));
            } catch (IllegalArgumentException invalidSource) {
                return false;
            }
        }
    }

    /** 공식 공개 목록에서 원문 번호가 한 번만 나타나는 행의 제목과 포스터만 추린다. */
    public static Map<String, Poster> postersFromExport(JsonNode export) {
        var seen = new HashSet<String>();
        var posters = new HashMap<String, Poster>();
        SeoulCultureWindow.forEachExportRow(export, row -> {
            String key;
            try {
                key = sourceKey(row);
            } catch (IllegalArgumentException invalidSource) {
                return;
            }
            if (!seen.add(key)) {
                posters.remove(key);
                return;
            }
            String title = text(row, "TITLE");
            String image = officialImage(row);
            if (title != null && image != null) posters.put(key, new Poster(title, image));
        });
        return Map.copyOf(posters);
    }

    private static String officialImage(JsonNode row) {
        return officialPoster(text(row, "MAIN_IMG"));
    }

    public static String officialPoster(String value) {
        if (value == null) return null;
        try {
            String address = value.strip();
            URI url = URI.create(address);
            return "https".equalsIgnoreCase(url.getScheme())
                    && "culture.seoul.go.kr".equalsIgnoreCase(url.getRawAuthority())
                    && "/cmmn/file/getImage.do".equals(url.getRawPath()) ? address : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static String webUrl(JsonNode row,String field) {
        String value=text(row,field);
        if (value==null) return null;
        try {
            URI uri=URI.create(value);
            if (uri.getHost()!=null && uri.getUserInfo()==null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) return value;
        } catch (IllegalArgumentException invalid) { /* 다른 행사 정보는 계속 수집한다. */ }
        return null;
    }

    static LocalDate date(JsonNode row, String field) {
        String value = text(row, field);
        if (value == null) throw new UnconfirmedPeriod(field + " 누락");
        try {
            if (value.length() == 10) {
                return LocalDate.parse(value);
            }
            LocalDateTime timestamp = LocalDateTime.parse(value.replace(' ', 'T'));
            // 실제 표본의 자정은 날짜 경계다. 새로 등장한 시각은 의미를 확인한 뒤 반영한다.
            if (!timestamp.toLocalTime().equals(LocalTime.MIDNIGHT)) {
                throw new UnconfirmedPeriod(field + "의 행사 시각 확인 필요");
            }
            return timestamp.toLocalDate();
        } catch (DateTimeException invalid) {
            throw new UnconfirmedPeriod(field + " 날짜 형식 오류");
        }
    }

    private static String required(JsonNode row, String field) {
        String value = text(row, field);
        if (value == null) {
            throw new IllegalArgumentException(field + " 누락");
        }
        return value;
    }

    private static String text(JsonNode row, String field) {
        String value = row.path(field).textValue();
        return value == null || value.isBlank() ? null : value.strip();
    }
}
