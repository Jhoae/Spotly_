package kr.spotly.visitor.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import kr.spotly.visitor.config.VisitorTokenConfiguration;
import kr.spotly.visitor.dto.VisitorAuth.*;
import kr.spotly.visitor.repository.VisitorAccounts;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("visitor-auth")
@RequiredArgsConstructor
public class VisitorAuthService {
    private final VisitorAccounts accounts;
    private final BCryptPasswordEncoder passwords;
    private final JwtEncoder encoder;
    // 없는 계정도 BCrypt 비교를 한 번 수행한다.
    private final String missingAccountHash = new BCryptPasswordEncoder().encode(UUID.randomUUID().toString());

    public Session signup(Signup input) {
        validatePassword(input.password());
        var member = new Member(UUID.randomUUID(), input.loginId(), input.loginId());
        var session = issue(member);
        if (!accounts.register(member, passwords.encode(input.password()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return session;
    }

    public Session login(Login input) {
        validatePassword(input.password());
        var credentials = accounts.byLoginId(input.loginId());
        String hash = credentials.map(VisitorAccounts.Credentials::hash).orElse(missingAccountHash);
        if (!passwords.matches(input.password(), hash) || credentials.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return issue(credentials.get().member());
    }

    public Member member(UUID id) {
        return accounts.byId(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private void validatePassword(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72 || password.indexOf(0) >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private Session issue(Member member) {
        var now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var expires = now.plus(Duration.ofMinutes(30));
        var claims = JwtClaimsSet.builder().issuer(VisitorTokenConfiguration.ISSUER)
                .subject(member.id().toString()).issuedAt(now).expiresAt(expires).build();
        var params = JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims);
        return new Session(encoder.encode(params).getTokenValue(), expires, member);
    }
}
