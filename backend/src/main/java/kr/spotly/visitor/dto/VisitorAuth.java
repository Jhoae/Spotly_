package kr.spotly.visitor.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public final class VisitorAuth {
    private VisitorAuth() {}

    private static final String LOGIN_ID = "[a-z0-9_-]{3,40}";

    private static String normalizeId(String loginId) {
        return loginId == null ? null : loginId.strip().toLowerCase(Locale.ROOT);
    }

    public record Signup(@NotBlank @Pattern(regexp = LOGIN_ID) String loginId,
                         @NotBlank @Size(min = 8, max = 72) String password) {
        public Signup { loginId = normalizeId(loginId); }
    }

    public record Login(@NotBlank @Pattern(regexp = LOGIN_ID) String loginId,
                        @NotBlank @Size(max = 72) String password) {
        public Login { loginId = normalizeId(loginId); }
    }

    public record Member(UUID id, String loginId, String name) {}
    public record Session(String accessToken, Instant expiresAt, Member user) {}
}
