package kr.spotly.visitor.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.spotly.visitor.repository.VenueDecisions;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@Profile("visitor-auth")
@RequestMapping("/api/operator/venues")
public class VenueDecisionController {
    private final VenueDecisions decisions;
    public record Decision(@Positive long revision,@NotBlank String decision,@NotBlank String memo) {}

    @GetMapping
    public List<Map<String,Object>> queue(@AuthenticationPrincipal Jwt jwt) {
        return decisions.queue(UUID.fromString(jwt.getSubject()));
    }
    @GetMapping("/{id}/history")
    public List<Map<String,Object>> history(@AuthenticationPrincipal Jwt jwt,@PathVariable long id) {
        return decisions.history(UUID.fromString(jwt.getSubject()),id);
    }
    @PostMapping("/{id}/decisions")
    public void decide(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody Decision input) {
        decisions.decide(UUID.fromString(jwt.getSubject()),id,input.revision(),input.decision(),input.memo());
    }
}
