package kr.spotly.workflow.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import kr.spotly.workflow.dto.ApprovalDelivery;
import kr.spotly.workflow.dto.LiveWorker;
import kr.spotly.workflow.entity.WorkflowDelivery;
import kr.spotly.workflow.repository.WorkflowDeliveryRepository;
import kr.spotly.workflow.repository.WorkflowJobRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Profile("live-worker")
public class LiveWorkerService {
    private final WorkflowJobRepository jobs;
    private final WorkflowDeliveryRepository deliveries;
    private final LiveApprovedJob approved;
    private final TransactionTemplate transactions;
    private final ObjectWriter evidenceWriter;
    private final long leaseSeconds;
    private final String configuredBase;

    public LiveWorkerService(WorkflowJobRepository jobs, LiveApprovedJob approved,
            TransactionTemplate transactions, ObjectMapper json, WorkflowDeliveryRepository deliveries,
            @Value("${spotly.workflow.live-lease-seconds:900}") long leaseSeconds,
            @Value("${spotly.workflow.worker-base-sha:}") String configuredBase) {
        if (leaseSeconds < 1) throw new IllegalArgumentException("양수 임대 기한이 필요합니다.");
        if (!configuredBase.matches("[a-f0-9]{40}")) throw new IllegalArgumentException("확인한 기준 Git 커밋이 필요합니다.");
        this.configuredBase = configuredBase;
        this.jobs = jobs;
        this.deliveries = deliveries;
        this.approved = approved;
        this.transactions = transactions;
        this.evidenceWriter = json.writerFor(LiveWorker.Completion.class);
        this.leaseSeconds = leaseSeconds;
    }

    public LiveWorker.Lease claim(long id, LiveWorker.Claim request) {
        return approved.apply(id, (job, scope) -> {
            requireCurrent(job.claim(request, configuredBase, jobs.databaseNow(), leaseSeconds));
            return job.lease(scope.summary(), scope.description());
        });
    }

    public void renew(long id, LiveWorker.Attempt request) {
        requireCurrent(approved.apply(id, (job, scope) -> job.renew(request, jobs.databaseNow(), leaseSeconds)));
    }

    public void resumeScope(long id, LiveWorker.Resume request) {
        approved.apply(id, (job, scope) -> {
            requireCurrent(job.resumeScope(request, configuredBase));
            var event = new ApprovalDelivery("jira:resume:" + id + ":" + request.attempt(),
                    request.issueKey(), request.inputVersion());
            deliveries.record(new WorkflowDelivery(event, request.approvalRevision(), "RESUMED_SCOPE_REQUIRED"));
            return null;
        });
    }

    public void complete(long id, LiveWorker.Completion request) {
        String evidence;
        try {
            evidence = evidenceWriter.writeValueAsString(request);
        } catch (JsonProcessingException invalid) {
            throw new IllegalArgumentException("작업 근거를 기록할 수 없습니다.", invalid);
        }
        requireCurrent(approved.apply(id, (job, scope) -> job.finish(request, evidence, jobs.databaseNow())));
    }

    public void hold(long id, LiveWorker.Hold request) {
        // 사용 권한 부족도 보고할 수 있도록, 사람 인계 자체에는 Jira 접속을 요구하지 않는다.
        requireCurrent(transactions.execute(tx -> {
            var job = jobs.findById(id).orElseThrow(LiveApprovedJob::conflict);
            return job.hold(request, jobs.databaseNow());
        }));
    }

    private static void requireCurrent(boolean allowed) {
        if (!allowed) throw LiveApprovedJob.conflict();
    }
}
