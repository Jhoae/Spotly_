package kr.spotly.workflow.service;

import java.util.List;
import java.util.Objects;
import kr.spotly.workflow.dto.LiveCi;
import kr.spotly.workflow.dto.LiveCi.Observation;
import kr.spotly.workflow.dto.LiveCi.State;
import kr.spotly.workflow.dto.ReviewRework.Action;
import kr.spotly.workflow.dto.ReviewRework.Event;
import kr.spotly.workflow.dto.ReviewRework.Receipt;
import kr.spotly.workflow.dto.ReviewRework.Work;
import kr.spotly.workflow.repository.LiveCiRepository;
import kr.spotly.workflow.repository.ReviewReworkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("live-publisher & !public & !ec2")
@RequiredArgsConstructor
public class ReviewReworkService {
    private final LiveApprovedJob approved;
    private final LiveCiRepository ci;
    private final ReviewReworkRepository reviews;

    public List<Receipt> history(long job) {
        return approved.apply(job, (locked, scope) -> reviews.history(job));
    }

    public Work handle(long job, Event e) {
        return approved.apply(job, (locked, scope) -> {
            var rounds = ci.rounds(job);
            if (rounds.isEmpty()) throw LiveApprovedJob.conflict();
            var last = rounds.getLast();
            var prior = reviews.find(e).orElse(null);
            if (prior != null && (prior.jobId() != job || prior.prNumber() != e.prNumber()
                    || !prior.reviewedSha().equals(e.reviewedSha()))) {
                throw LiveApprovedJob.conflict();
            }
            if (prior != null && !Objects.equals(prior.nextBaseSha(), e.nextBaseSha())) {
                if (e.action() != Action.RECEIVE || e.nextBaseSha() == null || !reviews.pinUnpreparedBase(job, e)) {
                    throw LiveApprovedJob.conflict();
                }
            }
            boolean published = prior != null && "PUBLISHED".equals(prior.state());
            boolean revised = prior != null && !prior.feedbackSha256().equals(e.feedbackSha256());
            if (revised && (published || e.action() != Action.RECEIVE)) throw LiveApprovedJob.conflict();
            if (published) {
                if (e.candidateSha() != null && !e.candidateSha().equals(prior.candidateSha())) throw LiveApprovedJob.conflict();
            } else {
                if (last.prNumber() != e.prNumber() || !last.headSha().equals(e.reviewedSha())) throw LiveApprovedJob.conflict();
                if (e.ciRunId() != null && (last.state() != State.FAILED || !e.ciRunId().equals(last.runId()))) {
                    throw LiveApprovedJob.conflict();
                }
                if (prior == null) {
                    if (e.action() != Action.RECEIVE || last.state() == State.RUNNING || last.state() == State.WAITING) {
                        throw LiveApprovedJob.conflict();
                    }
                    reviews.receive(job, e, editable(last) ? "RECEIVED" : "NEEDS_HUMAN");
                } else if (revised) {
                    reviews.revise(e, editable(last) ? "RECEIVED" : "NEEDS_HUMAN");
                } else if (e.action() != Action.RECEIVE) {
                    transition(e, prior, last);
                }
            }
            return new Work(reviews.find(e).orElseThrow(), scope.summary(), scope.description());
        });
    }

    private static boolean editable(Observation last) {
        return last.round() < LiveCi.MAX_ROUNDS && (last.state() == State.PASSED || last.state() == State.FAILED);
    }

    private void transition(Event e, Receipt prior, Observation last) {
        if (e.action() == Action.HANDOFF) {
            reviews.update(e, "NEEDS_HUMAN", prior.candidateSha());
            return;
        }
        if (!editable(last) || "NEEDS_HUMAN".equals(prior.state())
                || prior.candidateSha() != null && !prior.candidateSha().equals(e.candidateSha())) throw LiveApprovedJob.conflict();
        if (e.action() == Action.PREPARE) {
            reviews.update(e, "PREPARED", e.candidateSha());
            return;
        }
        if (!"PREPARED".equals(prior.state())) throw LiveApprovedJob.conflict();
        ci.insert(prior.jobId(), new Observation(e.prNumber(), last.round() + 1,
                Objects.requireNonNullElse(prior.nextBaseSha(), last.baseSha()), e.candidateSha(),
                last.headSha(), null, null, null, null, State.WAITING));
        reviews.update(e, "PUBLISHED", e.candidateSha());
    }
}
