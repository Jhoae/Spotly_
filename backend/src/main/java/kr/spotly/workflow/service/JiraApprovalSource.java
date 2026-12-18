package kr.spotly.workflow.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Pattern;
import kr.spotly.workflow.dto.ApprovalSnapshot;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class JiraApprovalSource {
    private static final Pattern SITE = Pattern.compile("https://[a-z0-9][a-z0-9-]*\\.atlassian\\.net/?");
    private static final Pattern CLOUD_ID = Pattern.compile(
            "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private final RestClient client;
    private final String site;
    private final String cloudId;
    private final String projectKey;
    private final String readyStatusId;
    private final String email;
    private final String apiToken;

    @Autowired
    public JiraApprovalSource(@Value("${spotly.jira.site:}") String site,
                              @Value("${spotly.jira.cloud-id:}") String cloudId,
                              @Value("${spotly.jira.project-key:SPOT}") String projectKey,
                              @Value("${spotly.jira.ready-status-id:}") String readyStatusId,
                              @Value("${spotly.jira.email:}") String email,
                              @Value("${spotly.jira.api-token:}") String apiToken) {
        this(httpClient(), site, cloudId, projectKey, readyStatusId, email, apiToken);
    }

    JiraApprovalSource(RestClient client, String site, String cloudId, String projectKey,
                       String readyStatusId, String email, String apiToken) {
        this.client = client;
        this.site = site;
        this.cloudId = cloudId;
        this.projectKey = projectKey;
        this.readyStatusId = readyStatusId;
        this.email = email;
        this.apiToken = apiToken;
    }

    public record Scope(ApprovalSnapshot approval, String summary, String description) {}

    public ApprovalSnapshot current(String issueKey) {
        return currentScope(issueKey).approval();
    }

    public Scope currentScope(String issueKey) {
        if (!projectKey.matches("[A-Z][A-Z0-9]+") || !SITE.matcher(site).matches()
                || !readyStatusId.matches("[0-9]+") || email.isBlank() || apiToken.isBlank()
                || (!cloudId.isEmpty() && !CLOUD_ID.matcher(cloudId).matches())) {
            throw new IllegalStateException("Jira 승인 조회 설정이 필요합니다.");
        }
        if (issueKey == null || issueKey.length() > 100 || !issueKey.matches(projectKey + "-[1-9][0-9]*")) {
            throw new IllegalArgumentException("승인 대상 Jira 프로젝트의 이슈 키가 필요합니다.");
        }
        String base = site.replaceFirst("/$", "");
        if (!cloudId.isEmpty()) {
            JsonNode tenant = read(client.get().uri(URI.create(base + "/_edge/tenant_info")));
            if (!cloudId.equalsIgnoreCase(tenant.path("cloudId").textValue())) {
                throw new IllegalStateException("지정한 Jira 사이트와 클라우드 ID가 일치하지 않습니다.");
            }
            base = "https://api.atlassian.com/ex/jira/" + cloudId;
        }
        String issueUrl = base + "/rest/api/3/issue/" + issueKey;
        String fieldsUrl = issueUrl + "?fields=updated,status,project,summary,description";
        JsonNode before = readIssueApi(fieldsUrl);
        JsonNode fields = before.path("fields");
        if (!issueKey.equals(before.path("key").textValue()) || !projectKey.equals(fields.at("/project/key").textValue())
                || !fields.has("description")) throw JiraApprovalHistory.incomplete();
        JiraApprovalHistory.requiredText(before.path("id"));
        JiraApprovalHistory.requiredText(fields.path("updated"));
        JiraApprovalHistory.requiredText(fields.path("summary"));
        String status = JiraApprovalHistory.requiredText(fields.at("/status/id"));
        JiraApprovalHistory history = new JiraApprovalHistory(readyStatusId);
        int offset = 0;
        int total = -1;
        do {
            JsonNode page = readIssueApi(issueUrl + "/changelog?startAt=" + offset + "&maxResults=100");
            int reportedTotal = integer(page.path("total"));
            JsonNode values = page.path("values");
            if (integer(page.path("startAt")) != offset || (total >= 0 && total != reportedTotal)
                    || !values.isArray() || values.size() > reportedTotal - offset
                    || (values.isEmpty() && offset < reportedTotal)) throw JiraApprovalHistory.incomplete();
            total = reportedTotal;
            for (JsonNode entry : values) history.add(entry);
            offset += values.size();
            if (!page.path("isLast").isBoolean() || page.get("isLast").booleanValue() != (offset == total)) {
                throw JiraApprovalHistory.incomplete();
            }
        } while (offset < total);
        JsonNode after = readIssueApi(fieldsUrl);
        if (!before.path("id").equals(after.path("id")) || !before.path("key").equals(after.path("key"))
                || !fields.equals(after.path("fields"))) throw JiraApprovalHistory.incomplete();
        JsonNode description = fields.path("description");
        var scope = new StringBuilder();
        if ("doc".equals(description.path("type").textValue())) appendScopeText(description, scope);
        String writtenScope = scope.toString().strip();
        return new Scope(history.snapshot(issueKey, status, !writtenScope.isBlank()),
                fields.get("summary").textValue(), writtenScope);
    }

    private static void appendScopeText(JsonNode node, StringBuilder scope) {
        String type = node.path("type").asText("");
        if ("text".equals(type) && node.path("text").isTextual()) {
            scope.append(node.get("text").textValue());
        }
        for (JsonNode child : node.path("content")) appendScopeText(child, scope);
        if ("paragraph".equals(type) || "heading".equals(type) || "hardBreak".equals(type)) scope.append('\n');
    }

    private JsonNode readIssueApi(String url) {
        return read(client.get().uri(URI.create(url))
                .headers(headers -> headers.setBasicAuth(email, apiToken, StandardCharsets.UTF_8)));
    }

    private static JsonNode read(RestClient.RequestHeadersSpec<?> request) {
        try {
            JsonNode result = request.accept(MediaType.APPLICATION_JSON)
                    .retrieve().onStatus(status -> status.value() != 200, (sent, response) -> {
                        throw new IllegalStateException("Jira가 승인 원본을 반환하지 않았습니다.");
                    }).body(JsonNode.class);
            if (result == null || !result.isObject()) throw JiraApprovalHistory.incomplete();
            return result;
        } catch (RestClientException unavailable) {
            // Jira 오류 본문에는 비공개 이슈 본문이 포함될 수 있다.
            throw new IllegalStateException("Jira에서 승인 원본을 조회하지 못했습니다.");
        }
    }

    private static int integer(JsonNode value) {
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {
            throw JiraApprovalHistory.incomplete();
        }
        return value.intValue();
    }

    private static RestClient httpClient() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(10));
        return RestClient.builder().requestFactory(factory).build();
    }
}
