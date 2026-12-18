package kr.spotly.workflow.service;

import java.util.Optional;
import kr.spotly.workflow.dto.JobLease;
import kr.spotly.workflow.repository.WorkflowJobRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class WorkerLeaseService {
    private final WorkflowJobRepository jobs;

    @Value("${spotly.workflow.lease-seconds:60}")
    private long leaseSeconds;

    public Optional<JobLease> claim(String workerId) {
        requireWorkerId(workerId);
        if (leaseSeconds <= 0) {
            throw new IllegalStateException("작업 확보 기한은 1초 이상이어야 합니다.");
        }
        return jobs.lockNextAvailableId().map(jobId -> {
            jobs.grantLease(jobId, workerId, leaseSeconds);
            return jobs.readLease(jobId);
        });
    }

    public boolean complete(long jobId, String workerId, long attempt, String result) {
        requireWorkerId(workerId);
        if (jobId <= 0 || attempt <= 0 || result == null || result.isBlank() || result.length() > 2000) {
            throw new IllegalArgumentException("양수 작업 ID·시도 번호와 2,000자 이내의 결과가 필요합니다.");
        }
        // MySQL의 현재 시각 함수는 문장의 시작 시각이다. 잠금을 기다린 시간까지 반영한 뒤 만료를 판정한다.
        if (jobs.findById(jobId).isEmpty()) {
            return false;
        }
        return jobs.finishCurrentLease(jobId, workerId, attempt, result) == 1;
    }

    private static void requireWorkerId(String workerId) {
        if (workerId == null || workerId.isBlank() || workerId.length() > 191) {
            throw new IllegalArgumentException("191자 이내의 작업자 ID가 필요합니다.");
        }
    }
}
