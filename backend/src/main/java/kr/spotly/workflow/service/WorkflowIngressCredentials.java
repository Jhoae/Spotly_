package kr.spotly.workflow.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile({"public & ec2", "jira-intake"})
public class WorkflowIngressCredentials {
    private static final String SIGNATURE_PREFIX = "sha256=";
    private final WorkerToken workerToken;
    private final SecretKeySpec webhookKey;

    public WorkflowIngressCredentials(@Value("${SPOTLY_WORKER_TOKEN:}") String workerToken,
                                      @Value("${SPOTLY_JIRA_WEBHOOK_SECRET:}") String webhookSecret) {
        if (workerToken.isBlank() || webhookSecret.isBlank() || workerToken.equals(webhookSecret)) {
            throw new IllegalArgumentException("EC2 requires separate worker and Jira webhook secrets");
        }
        this.workerToken = new WorkerToken(workerToken);
        this.webhookKey = new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public boolean acceptsWorker(String authorization) {
        return workerToken.accepts(authorization);
    }

    public boolean acceptsWebhook(String signature, byte[] body) {
        if (signature == null || !signature.startsWith(SIGNATURE_PREFIX)
                || signature.length() != SIGNATURE_PREFIX.length() + 64) {
            return false;
        }
        try {
            byte[] supplied = HexFormat.of().parseHex(signature, SIGNATURE_PREFIX.length(), signature.length());
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(webhookKey);
            return MessageDigest.isEqual(mac.doFinal(body), supplied);
        } catch (IllegalArgumentException invalidHex) {
            return false;
        } catch (GeneralSecurityException unavailableAlgorithm) {
            throw new IllegalStateException("Cannot verify Jira webhook signature", unavailableAlgorithm);
        }
    }
}
