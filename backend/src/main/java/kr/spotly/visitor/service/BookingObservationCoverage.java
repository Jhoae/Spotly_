package kr.spotly.visitor.service;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import kr.spotly.visitor.dto.ObservationGapMinute;
import kr.spotly.visitor.dto.ObservationGapMinute.Reason;
import kr.spotly.visitor.repository.BookingBurstReviews;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@Profile("visitor-auth")
@RequiredArgsConstructor
public class BookingObservationCoverage {
    private static final Logger LOG = LoggerFactory.getLogger(BookingObservationCoverage.class);
    private static final Duration WINDOW = Duration.ofHours(24);
    private final BookingBurstReviews reviews;
    private final Instant startedAt = Instant.now();
    // 같은 분·원인은 한 번만 기록한다. 쓰기 중에도 운영자 화면은 메모리의 최신 공백을 함께 읽는다.
    private final Map<ObservationGapMinute, Boolean> persisted = new HashMap<>();
    private State state = State.WAITING;
    private Instant lastAttemptAt;
    private final AtomicBoolean writeFailed = new AtomicBoolean();

    public enum State { WAITING, OBSERVED, UNAVAILABLE }
    public record Period(Instant start, Instant end, Set<Reason> reasons) {}
    public record Coverage(State state, Instant startedAt, Instant lastAttemptAt, List<Period> gaps) {}

    public synchronized void observed(Instant attemptAt) {
        if (lastAttemptAt == null || attemptAt.isAfter(lastAttemptAt)) {
            lastAttemptAt = attemptAt;
            state = State.OBSERVED;
        }
    }

    public synchronized void failed(Instant attemptAt, Reason reason) {
        persisted.putIfAbsent(new ObservationGapMinute(attemptAt.truncatedTo(ChronoUnit.MINUTES), reason), false);
        if (lastAttemptAt == null || !attemptAt.isBefore(lastAttemptAt)) {
            lastAttemptAt = attemptAt;
            state = State.UNAVAILABLE;
        }
    }

    @Scheduled(fixedDelay = 5000)
    @PreDestroy
    public void flush() {
        var cutoff = cutoff();
        List<ObservationGapMinute> pending;
        synchronized (this) {
            if (persisted.isEmpty()) return;
            persisted.keySet().removeIf(gap -> gap.minute().isBefore(cutoff));
            pending = persisted.entrySet().stream().filter(entry -> !entry.getValue()).map(Map.Entry::getKey).toList();
        }
        if (pending.isEmpty()) return;
        try {
            reviews.storeGapMinutes(pending, cutoff);
            synchronized (this) { pending.forEach(gap -> persisted.replace(gap, true)); }
            writeFailed.set(false);
        } catch (DataAccessException failure) {
            if (writeFailed.compareAndSet(false, true))
                LOG.warn("예약 감지 공백을 메모리에 보관하고 다시 기록합니다. 유형 {}", failure.getClass().getSimpleName());
        }
    }

    public Coverage snapshot() {
        var cutoff = cutoff();
        var minutes = new ArrayList<>(reviews.gapMinutesSince(cutoff));
        State latest;
        Instant last;
        synchronized (this) {
            persisted.keySet().stream().filter(gap -> !gap.minute().isBefore(cutoff)).forEach(minutes::add);
            last = lastAttemptAt;
            latest = last == null || last.isBefore(cutoff) ? State.WAITING : state;
        }
        return new Coverage(latest, startedAt, last, periods(minutes));
    }

    private static Instant cutoff() {
        return Instant.now().minus(WINDOW).truncatedTo(ChronoUnit.MINUTES);
    }

    private static List<Period> periods(List<ObservationGapMinute> samples) {
        var minutes = new TreeMap<Instant,Set<Reason>>();
        for (var sample : samples) {
            minutes.computeIfAbsent(sample.minute(), key -> EnumSet.noneOf(Reason.class)).add(sample.reason());
        }
        var result = new ArrayList<Period>();
        for (var entry : minutes.entrySet()) {
            var start = entry.getKey();
            var reasons = entry.getValue();
            if (!result.isEmpty() && result.getLast().end().equals(start)) {
                var previous = result.removeLast();
                reasons.addAll(previous.reasons());
                result.add(new Period(previous.start(), start.plusSeconds(60), reasons));
            } else {
                result.add(new Period(start, start.plusSeconds(60), reasons));
            }
        }
        Collections.reverse(result);
        return result;
    }
}
