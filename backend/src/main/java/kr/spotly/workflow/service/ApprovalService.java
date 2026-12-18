package kr.spotly.workflow.service;

import kr.spotly.workflow.dto.ApprovalDelivery;
import kr.spotly.workflow.dto.ApprovalSnapshot;
import kr.spotly.workflow.entity.WorkflowDelivery;
import kr.spotly.workflow.entity.WorkflowIssue;
import kr.spotly.workflow.entity.WorkflowJob;
import kr.spotly.workflow.repository.ApprovalRepository;
import kr.spotly.workflow.repository.WorkflowDeliveryRepository;
import kr.spotly.workflow.repository.WorkflowJobRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ApprovalService {
    private final ApprovalRepository issues;
    private final WorkflowDeliveryRepository deliveries;
    private final WorkflowJobRepository jobs;
    private final ApplicationEventPublisher events;

    @Value("${spotly.workflow.approver-id:}")
    private String authorizedApprover;

    public enum Result { QUEUED, ALREADY_QUEUED, DUPLICATE, STALE, NOT_APPROVED, DIFFERENT_SCOPE }
    public record JiraJobQueued(String issueKey) {}

    /** 호출자가 웹훅 본문과 별도로 승인 원본을 먼저 읽어 전달한다. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result receive(ApprovalDelivery event, ApprovalSnapshot current) {
        if (event.deliveryId().startsWith("jira:")) {
            throw new IllegalArgumentException("실제 Jira 수신 ID는 검증된 원본에서 정합니다.");
        }
        return apply(event, current);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result receiveJira(ApprovalSnapshot current) {
        String id = "jira:" + current.issueKey() + ":" + current.revision();
        Result result = apply(new ApprovalDelivery(id, current.issueKey(), current.inputVersion()), current);
        if (result == Result.QUEUED) events.publishEvent(new JiraJobQueued(current.issueKey()));
        return result;
    }

    private Result apply(ApprovalDelivery event, ApprovalSnapshot current) {
        if (!event.issueKey().equals(current.issueKey())) {
            throw new IllegalArgumentException("전달 이슈와 승인 원본이 다릅니다.");
        }
        String issueKey = current.issueKey();
        issues.ensureIssueExists(issueKey);
        WorkflowIssue issue = issues.findById(issueKey).orElseThrow();
        long previous = issue.revision();
        boolean duplicate = deliveries.alreadyReceived(event);
        // 재전송이라도 원본의 순번이 바뀌었으면 과거 승인의 대기 작업과 임대를 취소한다.
        if (current.revision() > previous) {
            issue.advanceTo(current.revision());
            jobs.cancelOlderActiveJobs(issueKey, current.revision());
        }
        if (duplicate) return Result.DUPLICATE;

        Result result;
        if (current.revision() < previous) {
            result = Result.STALE;
        } else if (!current.permits(authorizedApprover)) {
            result = Result.NOT_APPROVED;
        } else if (event.inputVersion() != current.inputVersion()) {
            result = Result.DIFFERENT_SCOPE;
        } else if (jobs.existsByIssueKeyAndApprovalRevision(issueKey, current.revision())) {
            result = Result.ALREADY_QUEUED;
        } else {
            jobs.save(new WorkflowJob(current));
            result = Result.QUEUED;
        }
        deliveries.record(new WorkflowDelivery(event, current.revision(), result.name()));
        return result;
    }
}
