package kr.spotly.workflow.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.NoSuchElementException;
import kr.spotly.workflow.dto.CiCandidate;
import kr.spotly.workflow.dto.CiEvent;
import kr.spotly.workflow.dto.CiSnapshot;
import kr.spotly.workflow.service.MockCiService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Profile("mock-worker & !public")
@RestController
@RequestMapping("/internal/mock-ci/jobs/{jobId}")
@RequiredArgsConstructor
public class MockCiController {
    private final MockCiService ci;

    @PostMapping(path = "/candidates", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CiSnapshot reserve(@PathVariable("jobId") long jobId, @RequestBody CiCandidate candidate,
                              HttpServletRequest connection) {
        LocalMockAccess.requireLoopback(connection);
        return ci.reserve(jobId, candidate);
    }

    @PostMapping(path = "/events", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CiSnapshot receive(@PathVariable("jobId") long jobId, @RequestBody CiEvent event,
                              HttpServletRequest connection) {
        LocalMockAccess.requireLoopback(connection);
        return ci.receive(jobId, event);
    }

    @GetMapping
    public CiSnapshot inspect(@PathVariable("jobId") long jobId, HttpServletRequest connection) {
        LocalMockAccess.requireLoopback(connection);
        return ci.inspect(jobId);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public void invalidInput() {}

    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public void conflict() {}

    @ExceptionHandler(NoSuchElementException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public void missingJob() {}
}
