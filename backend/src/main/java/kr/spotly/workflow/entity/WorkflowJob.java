package kr.spotly.workflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import kr.spotly.workflow.dto.ApprovalSnapshot;
import kr.spotly.workflow.dto.LiveWorker;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "workflow_job")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkflowJob {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "issue_key", nullable = false, length = 100)
    private String issueKey;

    @Column(name = "approval_revision", nullable = false)
    private long approvalRevision;

    @Column(name = "input_version", nullable = false)
    private long inputVersion;

    @Column(name = "approved_by", nullable = false, length = 191)
    private String approvedBy;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(nullable = false)
    private long attempt;

    @Column(name = "worker_id", length = 191)
    private String workerId;

    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    @Column(name = "base_sha", length = 40)
    private String baseSha;

    @Column(columnDefinition = "TEXT")
    private String result;

    public boolean matchesApproval(ApprovalSnapshot approval) {
        return issueKey.equals(approval.issueKey()) && approvalRevision == approval.revision()
                && inputVersion == approval.inputVersion() && approvedBy.equals(approval.approverId());
    }

    public boolean claim(LiveWorker.Claim request, String configuredBase, LocalDateTime now, long seconds) {
        // 최초 확보는 운영자가 지정한 커밋만, 이후의 모든 시도는 최초에 기록한 커밋만 허용한다.
        String requiredBase = baseSha == null ? configuredBase : baseSha;
        if (!issueKey.equals(request.issueKey()) || approvalRevision != request.approvalRevision()
                || inputVersion != request.inputVersion() || !requiredBase.equals(request.baseSha())) {
            return false;
        }
        if ("LEASED".equals(status) && leaseUntil.isAfter(now)) {
            return request.workerId().equals(workerId) && request.baseSha().equals(baseSha);
        }
        if ("READY".equals(status) && workerId != null && !workerId.equals(request.workerId())) return false;
        if (!"READY".equals(status) && !"LEASED".equals(status)) return false;
        status = "LEASED";
        workerId = request.workerId();
        baseSha = request.baseSha();
        attempt++;
        leaseUntil = now.plusSeconds(seconds);
        return true;
    }

    public LiveWorker.Lease lease(String summary, String description) {
        return new LiveWorker.Lease(id, workerId, attempt, issueKey, approvalRevision,
                inputVersion, baseSha, summary, description);
    }

    private boolean owns(String worker, long number) {
        return baseSha != null && worker.equals(workerId) && number == attempt;
    }

    private boolean active(String worker, long number, LocalDateTime now) {
        return "LEASED".equals(status) && owns(worker, number) && leaseUntil.isAfter(now);
    }

    public boolean renew(LiveWorker.Attempt request, LocalDateTime now, long seconds) {
        if (!active(request.workerId(), request.attempt(), now)) return false;
        leaseUntil = now.plusSeconds(seconds);
        return true;
    }

    public boolean finish(LiveWorker.Completion request, String evidence, LocalDateTime now) {
        if (!request.baseSha().equals(baseSha)) return false;
        if ("COMPLETED".equals(status)) {
            return owns(request.workerId(), request.attempt()) && evidence.equals(result);
        }
        if (!active(request.workerId(), request.attempt(), now)) return false;
        status = "COMPLETED";
        result = evidence;
        leaseUntil = null;
        return true;
    }

    public boolean hold(LiveWorker.Hold request, LocalDateTime now) {
        if ("NEEDS_HUMAN".equals(status)) {
            return owns(request.workerId(), request.attempt()) && request.reason().name().equals(result);
        }
        if (!active(request.workerId(), request.attempt(), now)) return false;
        status = "NEEDS_HUMAN";
        result = request.reason().name();
        leaseUntil = null;
        return true;
    }

    public boolean resumeScope(LiveWorker.Resume request, String configuredBase) {
        if (!"NEEDS_HUMAN".equals(status) || !LiveWorker.HoldReason.SCOPE_REQUIRED.name().equals(result)
                || attempt != request.attempt() || !issueKey.equals(request.issueKey())
                || approvalRevision != request.approvalRevision() || inputVersion != request.inputVersion()
                || !request.baseSha().equals(baseSha) || !configuredBase.equals(baseSha)) {
            return false;
        }
        // 전용 검사를 준비한 작업자가 가져가야 한다. 대상 생략 시 직전 담당자에게 돌려준다.
        if (request.workerId() != null) workerId = request.workerId();
        if (workerId == null) return false;
        status = "READY";
        result = null;
        return true;
    }

    public boolean completedAtRevision(long revision) {
        return "COMPLETED".equals(status) && approvalRevision == revision;
    }

    public String completedWorkerEvidence() {
        if (!"COMPLETED".equals(status) || baseSha == null || result == null) {
            throw new IllegalStateException("실제 작업자의 완료 근거가 필요합니다.");
        }
        return result;
    }

    public boolean ownsCompletion(LiveWorker.Completion completion) {
        return owns(completion.workerId(), completion.attempt()) && completion.baseSha().equals(baseSha);
    }

    public WorkflowJob(ApprovalSnapshot approval) {
        this.issueKey = approval.issueKey();
        this.approvalRevision = approval.revision();
        this.inputVersion = approval.inputVersion();
        this.approvedBy = approval.approverId();
        this.status = "READY";
    }
}
