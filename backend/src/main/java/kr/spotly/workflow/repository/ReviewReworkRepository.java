package kr.spotly.workflow.repository;

import java.util.List;
import java.util.Optional;
import kr.spotly.workflow.dto.ReviewRework.Event;
import kr.spotly.workflow.dto.ReviewRework.Receipt;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ReviewReworkRepository {
    private final JdbcTemplate db;

    public Optional<Receipt> find(Event e) {
        return db.query("SELECT * FROM workflow_pr_review WHERE review_id=? OR ci_run_id=?",
                DataClassRowMapper.newInstance(Receipt.class), e.reviewId(), e.ciRunId()).stream().findFirst();
    }

    public List<Receipt> history(long job) {
        return db.query("SELECT * FROM workflow_pr_review WHERE job_id=? ORDER BY id",
                DataClassRowMapper.newInstance(Receipt.class), job);
    }

    public void receive(long job, Event e, String state) {
        db.update("""
                INSERT INTO workflow_pr_review (review_id, ci_run_id, job_id, pr_number, reviewed_sha, feedback_sha256, state, next_base_sha)
                VALUES (?,?,?,?,?,?,?,?)
                """, e.reviewId(), e.ciRunId(), job, e.prNumber(), e.reviewedSha(), e.feedbackSha256(), state, e.nextBaseSha());
    }

    public void revise(Event e, String state) {
        db.update("UPDATE workflow_pr_review SET feedback_sha256=?, state=?, candidate_sha=NULL WHERE review_id=? OR ci_run_id=?",
                e.feedbackSha256(), state, e.reviewId(), e.ciRunId());
    }

    public boolean pinUnpreparedBase(long job, Event e) {
        return db.update("""
                UPDATE workflow_pr_review SET next_base_sha=?
                 WHERE job_id=? AND ci_run_id=? AND pr_number=? AND reviewed_sha=? AND feedback_sha256=?
                   AND state='RECEIVED' AND candidate_sha IS NULL AND next_base_sha IS NULL
                """, e.nextBaseSha(), job, e.ciRunId(), e.prNumber(), e.reviewedSha(), e.feedbackSha256()) == 1;
    }

    public void update(Event e, String state, String candidate) {
        db.update("UPDATE workflow_pr_review SET state=?,candidate_sha=? WHERE review_id=? OR ci_run_id=?", state, candidate, e.reviewId(), e.ciRunId());
    }
}
