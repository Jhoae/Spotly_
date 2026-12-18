package kr.spotly.workflow.repository;

import java.util.List;
import kr.spotly.workflow.dto.LiveCi.Observation;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class LiveCiRepository {
    private final JdbcTemplate db;

    // 호출 시 이 작업 행의 쓰기 잠금을 이미 소유한다. 빈 회차 범위까지 잠그면 다른 작업의 첫 INSERT와 경합한다.
    public List<Observation> rounds(long job) {
        return db.query("""
                SELECT pr_number, round_no AS round, base_sha, head_sha, previous_head_sha,
                       run_id, run_attempt, check_run_id, checkout_sha, state
                FROM workflow_pr_round WHERE job_id=? ORDER BY round_no
                """, DataClassRowMapper.newInstance(Observation.class), job);
    }

    public void insert(long job, Observation o) {
        db.update("""
                INSERT INTO workflow_pr_round (job_id,round_no,pr_number,base_sha,head_sha,previous_head_sha,
                    run_id,run_attempt,check_run_id,checkout_sha,state,workflow_path,check_name)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,'.github/workflows/spotly-pr.yml','spotly-pr-regression')
                """, job, o.round(), o.prNumber(), o.baseSha(), o.headSha(), o.previousHeadSha(),
                o.runId(), o.runAttempt(), o.checkRunId(), o.checkoutSha(), o.state().name());
    }

    public void update(long job, Observation o) {
        db.update("""
                UPDATE workflow_pr_round SET run_id=?,run_attempt=?,check_run_id=?,checkout_sha=?,state=?
                WHERE job_id=? AND round_no=?
                """, o.runId(), o.runAttempt(), o.checkRunId(), o.checkoutSha(), o.state().name(), job, o.round());
    }
}
