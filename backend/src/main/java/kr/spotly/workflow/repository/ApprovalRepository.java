package kr.spotly.workflow.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import kr.spotly.workflow.entity.WorkflowIssue;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface ApprovalRepository extends Repository<WorkflowIssue, String> {
    // 최초 전달도 잠글 행이 있도록 한다. 기존 이슈의 승인 순번은 유지한다.
    @Modifying
    @Query(value = """
            INSERT INTO workflow_issue (issue_key) VALUES (:issueKey)
            ON DUPLICATE KEY UPDATE revision = revision
            """, nativeQuery = true)
    void ensureIssueExists(@Param("issueKey") String issueKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<WorkflowIssue> findById(String issueKey);
}
