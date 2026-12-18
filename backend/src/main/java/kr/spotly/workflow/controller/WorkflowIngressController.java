package kr.spotly.workflow.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import kr.spotly.workflow.service.JiraApprovalSync;
import kr.spotly.workflow.service.WorkflowIngressCredentials;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile({"public & ec2", "jira-intake"})
@RequiredArgsConstructor
@Slf4j
public class WorkflowIngressController {
    private static final int MAX_WEBHOOK_BYTES = 1024 * 1024;
    private final WorkflowIngressCredentials credentials;
    private final ObjectMapper json;
    private final JiraApprovalSync approvals;
    @Value("${SPOTLY_JIRA_SIGNAL_ISSUE:}") private String signalIssue;

    /** Jira의 Exclude body 웹훅. 조회할 이슈는 운영자가 사전에 고정한다. */
    @PostMapping("/api/webhooks/jira/signal")
    public ResponseEntity<Void> receiveSignal(@RequestHeader(name = "X-Hub-Signature", required = false) String signature,
                                           HttpServletRequest request) throws IOException {
        if (signalIssue.isBlank()) return ResponseEntity.notFound().build();
        if (request.getInputStream().read() != -1) return ResponseEntity.badRequest().build();
        if (!credentials.acceptsWebhook(signature, new byte[0])) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return reconcile(signalIssue);
    }

    @GetMapping("/api/worker/ping")
    public ResponseEntity<Void> ping(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String token) {
        if (!credentials.acceptsWorker(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").build();
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping(path = "/api/webhooks/jira", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> receive(@RequestHeader(name = "X-Hub-Signature", required = false) String signature,
                                        HttpServletRequest request) throws IOException {
        if (signature == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        byte[] body = request.getInputStream().readNBytes(MAX_WEBHOOK_BYTES + 1);
        if (body.length > MAX_WEBHOOK_BYTES) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        }
        if (!credentials.acceptsWebhook(signature, body)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        JsonNode payload;
        try {
            payload = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(body);
        } catch (JsonProcessingException malformedJson) {
            return ResponseEntity.badRequest().build();
        }
        JsonNode event = payload == null ? null : payload.path("webhookEvent");
        if (event == null || !event.isTextual() || event.textValue().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        if ("spotly:ping".equals(event.textValue())) {
            return ResponseEntity.noContent().build();
        }
        if (!"jira:issue_updated".equals(event.textValue()) && !"jira:issue_created".equals(event.textValue())) {
            return ResponseEntity.badRequest().build();
        }
        String issueKey = payload.path("issue").path("key").textValue();
        if (issueKey == null || issueKey.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        return reconcile(issueKey);
    }

    private ResponseEntity<Void> reconcile(String issueKey) {
        try {
            approvals.reconcile(issueKey);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException invalidIssue) {
            return ResponseEntity.badRequest().build();
        } catch (TransactionException | DataAccessException storageFailure) {
            // MySQL의 EOF를 MVC가 발신자 연결 종료로 해석하면 빈 200이 전달될 수 있다.
            log.warn("Jira 승인 저장 결과를 확인하지 못했습니다. 재전송 필요 ({})",
                    storageFailure.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        } catch (IllegalStateException sourceUnavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }
}
