package kr.spotly.workflow.controller;

import java.io.IOException;
import java.util.List;
import jakarta.servlet.http.HttpServletResponse;
import kr.spotly.workflow.repository.WorkflowJobRepository;
import kr.spotly.workflow.service.WorkerToken;
import kr.spotly.workflow.service.WorkerWakeups;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@Profile("live-worker")
@RequiredArgsConstructor
@RequestMapping("/api/worker/queue")
public class WorkerQueueController {
    private final WorkerToken token;
    private final WorkerWakeups wakeups;
    private final WorkflowJobRepository jobs;
    @Value("${spotly.workflow.worker-base-sha}") private String base;

    @ModelAttribute
    void authenticate(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String header,
                      HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!token.accepts(header)) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }

    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events() throws IOException {
        return wakeups.subscribe();
    }

    @GetMapping("/jobs")
    public List<WorkflowJobRepository.PendingJob> pending(@RequestParam("worker") String worker) {
        if (!worker.matches("[a-zA-Z0-9_.-]{1,80}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return jobs.pendingForWorker(worker, base);
    }
}
