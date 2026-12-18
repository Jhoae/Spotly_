package kr.spotly.workflow.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Objects;
import kr.spotly.workflow.dto.LiveCi.Evidence;
import kr.spotly.workflow.dto.LiveCi.Observation;
import kr.spotly.workflow.dto.LiveCi.State;
import kr.spotly.workflow.dto.LiveWorker;
import kr.spotly.workflow.entity.WorkflowJob;
import kr.spotly.workflow.repository.LiveCiRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

// live-publisher : 승인된 코드 수정을 GitHub PR로 올리고, 검사 결과를 기록할 때 킴
// public : 방문자에게 행사 목록과 상세 화면을 제공할 때
// ec2	: 이 앱을 AWS의 가상 서버인 EC2에서 운영할 때


// 실행 상황                          | live-publisher | public | ec2 | 실제로 켜는 프로필
// --------------------------------|----------------|--------|-----|-------------------
// 맥에서 방문자용 행사 앱 실행           |       -        |   ON   |  -  | public
// 서울 EC2에서 방문자용 행사 앱 운영     |       -        |   ON   | ON  | public,ec2
// 맥에서 PR 게시 및 검사 기록 (Step 13)  |       ON       |   -    |  -  | live-publisher
// 맥에서 승인된 이슈의 코드 수정 (Step 12) |       -        |   -    |  -  | live-worker
// 맥에서 샘플 행사로 QA 화면 검사        |       -        |   -    |  -  | fixture


@Service
@Profile("live-publisher & !public & !ec2")
@RequiredArgsConstructor
public class LiveCiService {
    private final LiveApprovedJob approved;
    private final LiveCiRepository ci;
    private final ObjectMapper json;

    // 	“이 작업은 지금 어디까지 왔지?”라는 조회에 현재 상태와 검사 이력 반환
    public Evidence read(long id) {
        return inspect(id, null);
    }

    // 	“GitHub에서 새 검사 정보가 왔어”라는 요청을 받아 작업 이력에 반영
    public Evidence observe(long id, Observation observation) {
        return inspect(id, Objects.requireNonNull(observation));
    }

    // read와 observe의 공통 처리로, Jira 승인을 다시 확인하고 현재 상태를 정리
    private Evidence inspect(long id, Observation observation) {
        // mock 수신/작업과 분리한 Jira 작업만 잠근다. 원래 작업 결과 JSON은 읽기만 한다.
        return approved.apply(id, (job, scope) -> {
            var completion = completion(job);
            var rounds = ci.rounds(id);
            if (observation != null) apply(id, rounds, observation);
            var approval = scope.approval();
            String state = rounds.isEmpty() ? "AWAITING_PR" : rounds.getLast().workflowState();
            return new Evidence(id, approval.issueKey(), approval.revision(), approval.inputVersion(),
                    completion.baseSha(), completion.candidateSha(), completion.diffSha256(), state, List.copyOf(rounds));
        });
    }

    // 작업자가 제출한 완료 기록을 읽고, 이 작업의 작업자·시도 번호·기준 커밋과 맞는지 확인
    private LiveWorker.Completion completion(WorkflowJob job) {
        try {
            var completion = json.readValue(job.completedWorkerEvidence(), LiveWorker.Completion.class);
            if (!job.ownsCompletion(completion)) throw LiveApprovedJob.conflict();
            return completion;
        } catch (JsonProcessingException | IllegalStateException e) {
            throw LiveApprovedJob.conflict();
        }
    }

    // 들어온 정보가 기존 검사 회차의 갱신인지, 새 회차로 추가할 수 있는지 판단
    private void apply(long id, List<Observation> rounds, Observation incoming) {
        if (rounds.isEmpty()) {
            if (incoming.round() != 1) throw LiveApprovedJob.conflict();
        } else {
            var last = rounds.getLast();
            if (incoming.prNumber() != last.prNumber() || !incoming.baseSha().equals(last.baseSha())) {
                throw LiveApprovedJob.conflict();
            }
            if (incoming.round() == last.round()) {
                update(id, rounds, last, incoming);
                return;
            }
            if (last.state() != State.FAILED || incoming.round() != last.round() + 1
                    || !last.headSha().equals(incoming.previousHeadSha())) throw LiveApprovedJob.conflict();
        }
        ci.insert(id, incoming);
        rounds.add(incoming);
    }

    // 같은 회차의 상태를 갱신하되, 뒤늦게 온 ‘실행 중’ 소식이 이미 저장한 ‘통과’를 덮어쓰지 않게
    private void update(long id, List<Observation> rounds, Observation last, Observation incoming) {
        if (!incoming.headSha().equals(last.headSha()) || !Objects.equals(incoming.previousHeadSha(), last.previousHeadSha())
                || conflicts(last.runId(), incoming.runId()) || conflicts(last.checkRunId(), incoming.checkRunId())) {
            throw LiveApprovedJob.conflict();
        }
        if (last.equals(incoming) || incoming.state() == State.WAITING) return;
        if (last.state() != State.WAITING && last.state() != State.RUNNING) {
            if (incoming.state() == State.RUNNING) return;
            if (incoming.state() != last.state()) throw LiveApprovedJob.conflict();
        }
        // 같은 회차의 지연된 조회가 이미 관찰한 check ID나 checkout SHA를 지우지 않게 한다.
        var next = new Observation(incoming.prNumber(), incoming.round(), incoming.baseSha(), incoming.headSha(),
                incoming.previousHeadSha(), incoming.runId(), incoming.runAttempt(),
                incoming.checkRunId() != null ? incoming.checkRunId() : last.checkRunId(),
                incoming.checkoutSha() != null ? incoming.checkoutSha() : last.checkoutSha(), incoming.state());
        if (!next.equals(last)) {
            ci.update(id, next);
            rounds.set(rounds.size() - 1, next);
        }
    }

    // 기존 번호와 새 번호가 둘 다 있는데 서로 다르면 충돌
    private static boolean conflicts(Long previous, Long next) {
        return previous != null && next != null && !previous.equals(next);
    }
}
