package kr.spotly.workflow.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("live-worker")
public class WorkerToken {
    private static final String PREFIX = "Bearer ";
    private final byte[] expected;

    public WorkerToken(@Value("${SPOTLY_WORKER_TOKEN:}") String secret) {
        if (secret == null || secret.isBlank()) throw new IllegalArgumentException("작업자 인증 토큰이 필요합니다.");
        this.expected = secret.getBytes(StandardCharsets.UTF_8);
    }

    public boolean accepts(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) return false;
        byte[] supplied = authorization.substring(PREFIX.length()).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, supplied);
    }
}
