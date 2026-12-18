package kr.spotly.collector.seoul;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.HtmlUtils;

/** 서울시 문화행사 목록과 서울문화포털의 공식 상세 본문을 읽는다. */
public class SeoulCultureClient implements SeoulCulturePage.OfficialVerifier {
    private static final String DOWNLOAD = "https://datafile.seoul.go.kr/bigfile/iot/sheet/json/download.do";
    // 공개 표본의 고정 경로다. 뒤에는 범위를 검사한 행 번호만 붙인다.
    private static final String SAMPLE = "http://openapi.seoul.go.kr:8088/sample/json/culturalEventInfo/";
    private static final int SAMPLE_LIMIT = 5;
    private static final int MAX_BYTES = 1024 * 1024;
    private static final Pattern DETAIL_QUERY = Pattern.compile(
            "cultcode=[0-9]{1,191}(&menuNo=[0-9]{1,12})?|menuNo=[0-9]{1,12}&cultcode=[0-9]{1,191}");
    private static final Pattern HEADING = Pattern.compile("<h2\\b[^>]*>(.*?)</h2>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern NON_CONTENT = Pattern.compile(
            "<!--.*?-->|<(script|style)\\b[^>]*>.*?</\\1\\s*>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00a0]+");
    private static final Pattern WON_AMOUNT = Pattern.compile("([0-9]+(?:,[0-9]{3})*)\\s*원");

    private final RestClient http;
    private final ObjectMapper mapper = new ObjectMapper();

    public SeoulCultureClient() {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(8));
        http = RestClient.builder().requestFactory(factory).build();
    }

    SeoulCultureClient(RestClient http) {
        this.http = http;
    }

    public SeoulCulturePage fetch(int first, int last) {
        if (first < 1 || last < first || last > SAMPLE_LIMIT) {
            throw new IllegalArgumentException("공개 표본은 1~5번 범위에서만 조회할 수 있습니다");
        }
        URI url = URI.create(SAMPLE + first + "/" + last + "/");
        try {
            JsonNode response = mapper.readTree(read(url, MediaType.APPLICATION_JSON));
            if (response != null && response.path("culturalEventInfo").path("row").size() > last - first + 1) {
                throw new IllegalStateException("서울시 API 응답이 요청한 행 수를 초과했습니다");
            }
            return SeoulCulturePage.from(response, this);
        } catch (RestClientException | IOException error) {
            throw new IllegalStateException("서울시 API " + first + "~" + last + "번 조회 실패", error);
        }
    }

    SeoulCultureWindow window(LocalDate start) {
        var selection = new SeoulCultureWindow(start);
        readListing(selection::add);
        return selection;
    }

    SeoulCulturePage fetchHeld(List<String> keys) {
        var matches = new LinkedHashMap<String, List<JsonNode>>();
        for (String key : keys) matches.put(key, new ArrayList<>(2));
        readListing(row -> {
            String key;
            try {
                key = SeoulCulturePage.sourceKey(row);
            } catch (IllegalArgumentException unidentified) {
                return;
            }
            var rows = matches.get(key);
            if (rows != null && rows.size() < 2) rows.add(row);
        });
        return SeoulCulturePage.forHeldKeys(matches, this);
    }

    private void readListing(Consumer<JsonNode> visit) {
        var export = http.post().uri(DOWNLOAD).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body("infId=OA-15486&srvType=S&serviceKind=1&pageNo=1&ssUserId=SAMPLE_VIEW&strOrderby=DATE+DESC")
                .exchange((request, response) -> mapper.readTree(body(response, 64 * MAX_BYTES)));
        SeoulCultureWindow.forEachExportRow(export, visit);
    }

    @Override
    public SeoulCulturePage.Event verifyOfficialPage(SeoulCulturePage.Event event) {
        String text = verifiedIdentity(event.originalUrl(), event.title(), event.venue());
        if (!text.contains(event.startDate().toString()) || !text.contains(event.endDate().toString())
                || !includesIfPresent(text, event.scheduleText())) {
            throw new IllegalArgumentException("공식 행사 원문 내용 불일치");
        }
        if (!confirmsFee(text, event)) {
            return event.withoutConfirmedFee();
        }
        return event;
    }

    private static boolean confirmsFee(String text, SeoulCulturePage.Event event) {
        if (event.feeText() == null) return false;
        String price = normalize(event.feeText());
        if (price.isEmpty()) return false;
        var amount = WON_AMOUNT.matcher(price);
        if (amount.matches()) {
            boolean zero = amount.group(1).chars().allMatch(c -> c == '0' || c == ',');
            if ((event.fee() == SeoulCulturePage.Fee.FREE && !zero) || (event.fee() == SeoulCulturePage.Fee.PAID && zero)) {
                return false;
            }
        }
        if ((event.fee() == SeoulCulturePage.Fee.FREE && price.equals("유료"))
                || (event.fee() == SeoulCulturePage.Fee.PAID && price.equals("무료"))) {
            return false;
        }
        // “0원”이 공식 본문의 “10,000원” 뒤에 포함된 것만으로 무료를 확정하지 않는다.
        return Character.isDigit(price.charAt(0))
                ? Pattern.compile("(?<![0-9,])" + Pattern.quote(price)).matcher(text).find()
                : text.contains(price);
    }

    @Override
    public boolean verifyScheduleNotice(SeoulCulturePage.ScheduleNotice notice) {
        verifiedIdentity(notice.originalUrl(), notice.title(), notice.venue());
        return true;
    }

    private String verifiedIdentity(URI url, String sourceTitle, String venue) {
        SeoulCulturePage.sourceKey(url);
        if (url.getRawFragment() != null || !DETAIL_QUERY.matcher(url.getRawQuery()).matches()) {
            throw new IllegalArgumentException("서울문화포털 상세 주소 쿼리 확인 필요");
        }
        String html;
        try {
            html = new String(read(url, MediaType.TEXT_HTML), StandardCharsets.UTF_8);
        } catch (RestClientResponseException unavailable) {
            throw new IllegalArgumentException("공식 원문 조회 실패 (HTTP " + unavailable.getStatusCode().value() + ")");
        } catch (RestClientException | IllegalStateException unavailable) {
            throw new IllegalArgumentException("공식 원문 응답을 읽지 못함");
        }
        String content = NON_CONTENT.matcher(html).replaceAll(" ");
        String title = normalize(sourceTitle);
        String text = visibleText(content);
        boolean headingMatches = HEADING.matcher(content).results().anyMatch(match -> visibleText(match.group(1)).equals(title));
        if (!headingMatches || !includesIfPresent(text, venue)) {
            throw new IllegalArgumentException("공식 행사 원문 내용 불일치");
        }
        return text;
    }

    private byte[] read(URI url, MediaType type) {
        return http.get().uri(url).accept(type).exchange((request, response) -> body(response, MAX_BYTES));
    }

    private static byte[] body(ClientHttpResponse response, int limit) throws IOException {
        var status = response.getStatusCode();
        if (status.value() != 200) {
            throw new RestClientResponseException("서울시 HTTP " + status.value(), status, "", null, null, null);
        }
        byte[] body = response.getBody().readNBytes(limit + 1);
        if (body.length > limit) {
            throw new IllegalStateException("서울시 응답 크기 초과");
        }
        return body;
    }

    private static String visibleText(String html) {
        return normalize(HtmlUtils.htmlUnescape(TAG.matcher(html).replaceAll(" ")));
    }

    private static boolean includesIfPresent(String text, String value) {
        return value == null || text.contains(normalize(value));
    }

    private static String normalize(String text) {
        return WHITESPACE.matcher(text).replaceAll(" ").strip();
    }
}
