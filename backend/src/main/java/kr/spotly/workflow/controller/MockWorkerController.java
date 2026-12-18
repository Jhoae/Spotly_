package kr.spotly.workflow.controller;

import jakarta.servlet.http.HttpServletRequest;
import kr.spotly.workflow.dto.JobLease;
import kr.spotly.workflow.dto.WorkerClaimRequest;
import kr.spotly.workflow.dto.WorkerCompletionRequest;
import kr.spotly.workflow.service.WorkerLeaseService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Profile("mock-worker & !public & !live-worker")
@RestController
@RequestMapping(path = "/internal/mock-worker/jobs", consumes = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class MockWorkerController {
    private final WorkerLeaseService leases;

    @PostMapping("/claim")
    public ResponseEntity<JobLease> claim(@RequestBody WorkerClaimRequest request, HttpServletRequest connection) {
        LocalMockAccess.requireLoopback(connection);
        return leases.claim(request.workerId())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{jobId}/complete")
    public ResponseEntity<Void> complete(@PathVariable("jobId") long jobId, @RequestBody WorkerCompletionRequest request,
                                         HttpServletRequest connection) {
        LocalMockAccess.requireLoopback(connection);
        if (leases.complete(jobId, request.workerId(), request.attempt(), request.result())) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.status(HttpStatus.CONFLICT).build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public void invalidInput() {}
}
