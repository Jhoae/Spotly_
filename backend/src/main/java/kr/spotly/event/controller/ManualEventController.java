package kr.spotly.event.controller;

import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import kr.spotly.event.dto.ManualEventInput;
import kr.spotly.event.service.EventAdminCredential;
import kr.spotly.event.repository.ManualEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/manual-events")
@Profile("event-admin & !public")
@RequiredArgsConstructor
public class ManualEventController {
    private final EventAdminCredential credential;
    private final ManualEventRepository events;
    private final Clock clock;

    @PutMapping("/{sourceKey}")
    public ResponseEntity<ManualEventRepository.Result> save(@PathVariable("sourceKey") UUID sourceKey, @RequestBody ManualEventInput input,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        if (!credential.accepts(authorization)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").build();
        }
        input.validate(LocalDate.now(clock));
        var result = events.save(sourceKey, input, credential.operator());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .location(URI.create("/api/events/" + result.eventId())).body(result);
    }
}
