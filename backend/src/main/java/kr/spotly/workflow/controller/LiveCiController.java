package kr.spotly.workflow.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import kr.spotly.workflow.dto.LiveCi.Evidence;
import kr.spotly.workflow.dto.LiveCi.Observation;
import java.util.List;
import kr.spotly.workflow.dto.ReviewRework;
import kr.spotly.workflow.service.ReviewReworkService;
import kr.spotly.workflow.service.LiveCiService;
import kr.spotly.workflow.service.WorkerToken;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("live-publisher & !public & !ec2")
@RequestMapping("/api/publisher/jobs/{jobId}")
public class LiveCiController {
    private final LiveCiService ci;
    private final ReviewReworkService reviews;
    private final WorkerToken token;

    public LiveCiController(LiveCiService ci, ReviewReworkService reviews, @Value("${SPOTLY_PUBLISHER_TOKEN:}") String publisher,
                            @Value("${SPOTLY_WORKER_TOKEN:}") String worker,
                            @Value("${SPOTLY_JIRA_WEBHOOK_SECRET:}") String webhook,
                            @Value("${spotly.jira.api-token:}") String jiraReadToken) {
        if (publisher.isBlank() || publisher.equals(worker) || publisher.equals(webhook) || publisher.equals(jiraReadToken)) {
            throw new IllegalArgumentException("게시자 전용 로컬 토큰을 설정하세요.");
        }
        this.ci = ci;
        this.reviews = reviews;
        this.token = new WorkerToken(publisher);
    }

    @ModelAttribute
    public void authenticate(HttpServletRequest connection, HttpServletResponse response) {
        LocalMockAccess.requireLoopback(connection);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!token.accepts(connection.getHeader(HttpHeaders.AUTHORIZATION))) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }

    @GetMapping
    public Evidence read(@PathVariable("jobId") long jobId) {
        return ci.read(jobId);
    }

    @PostMapping(path = "/observations", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Evidence observe(@PathVariable("jobId") long jobId, @RequestBody Observation observation) {
        return ci.observe(jobId, observation);
    }

    @GetMapping("/reviews")
    public List<ReviewRework.Receipt> reviewHistory(@PathVariable("jobId") long jobId) {
        return reviews.history(jobId);
    }

    @PostMapping(path = "/reviews", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ReviewRework.Work review(@PathVariable("jobId") long jobId, @RequestBody ReviewRework.Event event) {
        return reviews.handle(jobId, event);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public void conflictingGitHubIdentity() {}

    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public void unavailable() {}
}
