package kr.spotly.visitor.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.spotly.visitor.repository.BookingBurstReviews;
import kr.spotly.visitor.service.BookingObservationCoverage;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("visitor-auth")
@RequiredArgsConstructor
@RequestMapping("/api/operator/booking-bursts")
public class BookingBurstController {
    private final BookingBurstReviews reviews;
    private final BookingObservationCoverage coverage;
    public record Decision(@NotBlank String decision) {}
    public record Overview(List<Map<String,Object>> reviews, BookingObservationCoverage.Coverage coverage) {}

    @GetMapping
    public List<Map<String,Object>> list(@AuthenticationPrincipal Jwt jwt,
                                         @RequestParam(defaultValue = "false") boolean completed) {
        return reviews.list(UUID.fromString(jwt.getSubject()), completed);
    }

    @GetMapping("/overview")
    public Overview overview(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "false") boolean completed) {
        var visibleReviews = reviews.list(UUID.fromString(jwt.getSubject()), completed);
        return new Overview(visibleReviews, coverage.snapshot());
    }

    @PostMapping("/{id}/decision")
    public void decide(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @RequestBody @Valid Decision decision) {
        reviews.review(UUID.fromString(jwt.getSubject()), id, decision.decision());
    }
}
