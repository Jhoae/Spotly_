package kr.spotly.workflow.service;

import java.sql.SQLException;
import java.util.List;
import kr.spotly.workflow.dto.CiCandidate;
import kr.spotly.workflow.dto.CiEvent;
import kr.spotly.workflow.dto.CiSnapshot;
import kr.spotly.workflow.entity.WorkflowCiEvent;
import kr.spotly.workflow.entity.WorkflowCiRound;
import kr.spotly.workflow.repository.ApprovalRepository;
import kr.spotly.workflow.repository.WorkflowCiEventRepository;
import kr.spotly.workflow.repository.WorkflowCiRoundRepository;
import kr.spotly.workflow.repository.WorkflowJobRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class MockCiService {
    private final ApprovalRepository issues;
    private final WorkflowJobRepository jobs;
    private final WorkflowCiRoundRepository rounds;
    private final WorkflowCiEventRepository events;

    /** 모의 게시자가 지정한 후보에 회차를 예약한다. 실제 CI 실행 횟수는 실행 통지가 와야 증가한다. */
    public CiSnapshot reserve(long jobId, CiCandidate candidate) {
        var slots = lockedSlots(jobId);
        if (slots.stream().anyMatch(slot -> slot.candidate().equals(candidate))) {
            return snapshot(jobId, slots);
        }
        if (!slots.isEmpty()) {
            var previous = slots.getLast();
            if (!previous.allowsFix()) {
                throw new IllegalStateException("현재 승인 사이클에서 추가 수정을 예약할 수 없습니다.");
            }
            if (previous.candidate().sha().equals(candidate.sha())
                    || !previous.candidate().workflow().equals(candidate.workflow())) {
                throw new IllegalStateException("수정한 커밋에 같은 검증 묶음을 실행해야 합니다.");
            }
        }
        var next = new WorkflowCiRound(jobId, slots.size() + 1, candidate);
        try {
            rounds.save(next);
        } catch (DataIntegrityViolationException ex) {
            // 서로 다른 승인 작업이 동시에 같은 모의 실행을 지정해도 MySQL 유일 키가 마지막으로 막는다.
            if (ex.getMostSpecificCause() instanceof SQLException sql && sql.getErrorCode() == 1062) {
                throw new IllegalStateException("이미 예약된 CI 회차 또는 실행입니다.", ex);
            }
            throw ex;
        }
        slots.add(next);
        return snapshot(jobId, slots);
    }

    /** 수신 이력과 해당 회차의 전이를 같은 트랜잭션에 남긴다. */
    public CiSnapshot receive(long jobId, CiEvent event) {
        CiCandidate candidate = event.candidate();
        var slots = lockedSlots(jobId);
        String disposition;
        if (events.existsByJobIdAndDeliveryId(jobId, event.deliveryId())) {
            disposition = "DUPLICATE_DELIVERY";
        } else if (event.kind() == CiEvent.Kind.DEPLOY_SMOKE_PASSED
                || event.kind() == CiEvent.Kind.DEPLOY_SMOKE_FAILED) {
            disposition = "DEPLOY_SMOKE";
        } else if (slots.isEmpty() || !slots.getLast().candidate().equals(candidate)) {
            disposition = "STALE";
        } else if (event.kind() == CiEvent.Kind.WAITING) {
            disposition = "WAITING";
        } else {
            disposition = slots.getLast().observe(event.kind()) ? "APPLIED" : "DUPLICATE_RUN";
        }
        events.save(new WorkflowCiEvent(jobId, event, candidate, disposition));
        return snapshot(jobId, slots);
    }

    public CiSnapshot inspect(long jobId) {
        return snapshot(jobId, lockedSlots(jobId));
    }

    private List<WorkflowCiRound> lockedSlots(long jobId) {
        if (jobId < 1) {
            throw new IllegalArgumentException("양수 작업 ID가 필요합니다.");
        }
        // 승인 변경과 같은 순서(이슈 → 작업)로 잠그고, 잠금을 얻은 뒤 최신 승인과 작업 완료를 확인한다.
        String issueKey = jobs.findIssueKey(jobId).orElseThrow();
        long revision = issues.findById(issueKey).orElseThrow().revision();
        if (!jobs.findById(jobId).orElseThrow().completedAtRevision(revision) || jobs.findJiraIssueKey(jobId).isPresent()) {
            throw new IllegalStateException("최신 승인 범위에서 작업자가 완료한 작업만 CI로 검증할 수 있습니다.");
        }
        return rounds.findByJobIdOrderByRoundNo(jobId);
    }

    private static CiSnapshot snapshot(long jobId, List<WorkflowCiRound> slots) {
        if (slots.isEmpty()) {
            return new CiSnapshot(jobId, "AWAITING_CANDIDATE", 0, 0, 0, null);
        }
        var current = slots.getLast();
        int runs = (int) slots.stream().filter(WorkflowCiRound::hasRun).count();
        return new CiSnapshot(jobId, current.state(), runs, slots.size() - 1, slots.size(), current.candidate());
    }
}
