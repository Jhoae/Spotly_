package kr.spotly.workflow.repository;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.List;
import kr.spotly.workflow.dto.JobLease;
import kr.spotly.workflow.entity.WorkflowJob;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface WorkflowJobRepository extends Repository<WorkflowJob, Long> {
    // Step 11에서 실제 Jira 승인과 같은 트랜잭션에 남긴 수신 이력으로 기존 작업도 구분한다.
    String QUEUED_BY_JIRA = """
            EXISTS (SELECT 1 FROM workflow_delivery delivery
                WHERE delivery.delivery_id = CONCAT('jira:', job.issue_key, ':', job.approval_revision)
                  AND delivery.issue_key = job.issue_key AND delivery.revision = job.approval_revision
                  AND delivery.input_version = job.input_version AND delivery.outcome = 'QUEUED')
            """;

    @Query(value = "SELECT job.issue_key FROM workflow_job job WHERE job.id = :id AND " + QUEUED_BY_JIRA, nativeQuery = true)
    Optional<String> findJiraIssueKey(@Param("id") long id);

    interface PendingJob {
        long getJobId();
        String getIssueKey();
        long getApprovalRevision();
        long getInputVersion();
        String getBaseSha();
    }

    @Query(value = """
            SELECT job.id AS jobId, job.issue_key AS issueKey, job.approval_revision AS approvalRevision,
                   job.input_version AS inputVersion, COALESCE(job.base_sha, :base) AS baseSha
            FROM workflow_job job WHERE
                ((job.status = 'READY' AND job.worker_id IS NULL)
                  OR (job.status IN ('READY', 'LEASED') AND job.worker_id = :worker))
                AND
            """ + QUEUED_BY_JIRA + " ORDER BY job.id", nativeQuery = true)
    List<PendingJob> pendingForWorker(@Param("worker") String worker, @Param("base") String base);

    boolean existsByIssueKeyAndApprovalRevision(String issueKey, long approvalRevision);

    WorkflowJob save(WorkflowJob job);

    @Query("select job.issueKey from WorkflowJob job where job.id = :id")
    Optional<String> findIssueKey(@Param("id") long id);

    @Modifying
    @Query("""
            update WorkflowJob job set job.status = 'CANCELLED'
            where job.issueKey = :issueKey and job.status in ('READY', 'LEASED')
              and job.approvalRevision < :revision
            """)
    void cancelOlderActiveJobs(@Param("issueKey") String issueKey, @Param("revision") long revision);

    @Query(value = """
            SELECT job.id FROM workflow_job job
            WHERE (job.status = 'READY' OR (job.status = 'LEASED' AND job.lease_until <= UTC_TIMESTAMP(6)))
              AND job.base_sha IS NULL AND NOT
            """ + QUEUED_BY_JIRA + " ORDER BY job.id LIMIT 1 FOR UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<Long> lockNextAvailableId();

    @Modifying
    @Query(value = """
            UPDATE workflow_job
            SET status = 'LEASED', worker_id = :workerId, attempt = attempt + 1,
                lease_until = TIMESTAMPADD(SECOND, :seconds, UTC_TIMESTAMP(6))
            WHERE id = :id
            """, nativeQuery = true)
    void grantLease(@Param("id") long id, @Param("workerId") String workerId, @Param("seconds") long seconds);

    @Query("""
            select new kr.spotly.workflow.dto.JobLease(job.id, job.issueKey, job.inputVersion, job.attempt, job.workerId)
            from WorkflowJob job where job.id = :id
            """)
    JobLease readLease(@Param("id") long id);

    @Query(value = "SELECT UTC_TIMESTAMP(6)", nativeQuery = true)
    LocalDateTime databaseNow();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<WorkflowJob> findById(Long id);

    @Modifying
    @Query(value = """
            UPDATE workflow_job job SET status = 'COMPLETED', result = :result
            WHERE job.id = :id AND job.status = 'LEASED' AND job.worker_id = :workerId
              AND job.attempt = :attempt AND job.lease_until > UTC_TIMESTAMP(6)
              AND job.base_sha IS NULL AND NOT
            """ + QUEUED_BY_JIRA, nativeQuery = true)
    int finishCurrentLease(@Param("id") long id, @Param("workerId") String workerId,
                           @Param("attempt") long attempt, @Param("result") String result);
}
