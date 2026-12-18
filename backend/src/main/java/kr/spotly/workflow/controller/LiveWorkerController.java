package kr.spotly.workflow.controller;

import jakarta.servlet.http.HttpServletResponse;
import kr.spotly.workflow.dto.LiveWorker;
import kr.spotly.workflow.service.LiveWorkerService;
import kr.spotly.workflow.service.WorkerToken;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("live-worker")
@RequiredArgsConstructor
@RequestMapping(path = "/api/worker/jobs/{jobId}", consumes = MediaType.APPLICATION_JSON_VALUE)
public class LiveWorkerController {
    private final LiveWorkerService worker;
    private final WorkerToken token;

    @ModelAttribute
    public void authenticate(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                             HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!token.accepts(authorization)) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }

    @PostMapping("/claim")
    public LiveWorker.Lease claim(@PathVariable("jobId") long id, @RequestBody LiveWorker.Claim request) {
        return worker.claim(id, request);
    }

    @PostMapping("/renew")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void renew(@PathVariable("jobId") long id, @RequestBody LiveWorker.Attempt request) {
        worker.renew(id, request);
    }

    @PostMapping("/complete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void complete(@PathVariable("jobId") long id, @RequestBody LiveWorker.Completion request) {
        worker.complete(id, request);
    }

    @PostMapping("/hold")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hold(@PathVariable("jobId") long id, @RequestBody LiveWorker.Hold request) {
        worker.hold(id, request);
    }

    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public void unavailable() {}
}
