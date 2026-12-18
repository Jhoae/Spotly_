package kr.spotly.event.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("event-admin & !public")
public class EventAdminCredential {
    private final String operator;
    private final byte[] token;

    public EventAdminCredential(@Value("${spotly.event.admin.id:}") String operator,
                                @Value("${spotly.event.admin.token:}") String secret) {
        if (operator.isBlank() || !secret.matches("[A-Za-z0-9._~-]{32,256}")) {
            throw new IllegalArgumentException("행사 관리자 식별자와 전용 난수 토큰(32자 이상)이 필요합니다.");
        }
        this.operator = operator.strip();
        this.token = secret.getBytes(StandardCharsets.UTF_8);
    }

    public boolean accepts(String authorization) {
        return authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                && MessageDigest.isEqual(token, authorization.substring(7).getBytes(StandardCharsets.UTF_8));
    }

    public String operator() {
        return operator;
    }
}
