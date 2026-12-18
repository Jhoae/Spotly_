package kr.spotly.visitor.controller;

import jakarta.validation.Valid;
import java.util.UUID;
import kr.spotly.visitor.dto.VisitorAuth.*;
import kr.spotly.visitor.service.VisitorAuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("visitor-auth")
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class VisitorAuthController {
    private final VisitorAuthService auth;

    @PostMapping(value = "/signup", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Session signup(@Valid @RequestBody Signup signup) { return auth.signup(signup); }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Session login(@Valid @RequestBody Login login) { return auth.login(login); }

    // 기본 입력 검증 예외 메시지에는 거절된 비밀번호가 포함될 수 있다.
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public void invalidForm() {}

    @GetMapping("/me")
    public Member currentMember(@AuthenticationPrincipal Jwt jwt) {
        return auth.member(UUID.fromString(jwt.getSubject()));
    }
}
