package kr.spotly.visitor.controller;

import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.spotly.visitor.dto.BookingReceipt;
import kr.spotly.visitor.repository.VisitorActivity;
import kr.spotly.visitor.service.BookingBurstMonitor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("visitor-auth")
@RequiredArgsConstructor
@RequestMapping("/api/member")
public class MemberActivityController {
    private final VisitorActivity activity;
    private final BookingBurstMonitor bursts;

    @GetMapping("/saved")
    public List<Map<String,Object>> saved(@AuthenticationPrincipal Jwt jwt) {
        return activity.saved(UUID.fromString(jwt.getSubject()));
    }

    @PutMapping("/saved/{event}")
    public void save(@AuthenticationPrincipal Jwt jwt,@PathVariable long event) {
        activity.save(UUID.fromString(jwt.getSubject()), event);
    }

    @DeleteMapping("/saved/{event}")
    public void unsave(@AuthenticationPrincipal Jwt jwt,@PathVariable long event) {
        activity.unsave(UUID.fromString(jwt.getSubject()),event);
    }

    @GetMapping("/bookings")
    public List<Map<String,Object>> bookings(@AuthenticationPrincipal Jwt jwt) {
        return activity.bookings(UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("/sessions/{session}/booking")
    public BookingReceipt reserve(@AuthenticationPrincipal Jwt jwt, @PathVariable long session,
            @RequestHeader("Idempotency-Key")
            @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String requestId) {
        UUID member = UUID.fromString(jwt.getSubject());
        bursts.observe(member, session);
        return activity.reserve(member, session, UUID.fromString(requestId));
    }

    @DeleteMapping("/bookings/{id}")
    public void cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {
        activity.cancel(UUID.fromString(jwt.getSubject()),id);
    }
}
