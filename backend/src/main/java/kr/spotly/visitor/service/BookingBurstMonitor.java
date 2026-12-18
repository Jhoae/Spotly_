package kr.spotly.visitor.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import kr.spotly.visitor.config.VisitorRedis;
import kr.spotly.visitor.dto.ObservationGapMinute.Reason;
import kr.spotly.visitor.repository.BookingBurstReviews;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import redis.clients.jedis.exceptions.JedisException;

@Service
@Profile("visitor-auth")
@RequiredArgsConstructor
public class BookingBurstMonitor {
    private static final Logger LOG = LoggerFactory.getLogger(BookingBurstMonitor.class);
    private static final int THRESHOLD = 16;
    // 직전 15회 중 가장 오래된 요청이 1초 안이면 현재 요청이 16번째다.
    private static final String OBSERVE = """
            local threshold = tonumber(ARGV[1])
            local clock = redis.call('TIME')
            local now = tonumber(clock[1]) * 1000000 + tonumber(clock[2])
            local first = redis.call('LINDEX', KEYS[1], threshold - 2)
            redis.call('LPUSH', KEYS[1], string.format('%.0f', now))
            redis.call('LTRIM', KEYS[1], 0, threshold - 2)
            redis.call('PEXPIRE', KEYS[1], 1000)
            if first and now >= tonumber(first) and now - tonumber(first) < 1000000
               and redis.call('SET', KEYS[2], '1', 'NX', 'PX', 1000) then
                return {tonumber(first), now}
            end
            return {}
            """;
    private final VisitorRedis connections;
    private final BookingBurstReviews reviews;
    private final BookingObservationCoverage coverage;
    private final AtomicBoolean degraded = new AtomicBoolean();

    public void observe(UUID member, long session) {
        String key = "spotly:booking:{" + member + "}";
        Instant attemptAt = Instant.now();
        Reason failureStage = Reason.REDIS_CONNECTION;
        try {
            List<?> sample;
            try (var redis = connections.connection()) {
                failureStage = Reason.REDIS_COMMAND;
                sample = (List<?>) redis.eval(OBSERVE, List.of(key, key + ":reported"), List.of(String.valueOf(THRESHOLD)));
            }
            if (!sample.isEmpty()) {
                failureStage = Reason.REVIEW_STORE;
                reviews.record(member, session, instant((long) sample.get(0)), instant((long) sample.get(1)), THRESHOLD);
            }
            degraded.set(false);
            coverage.observed(attemptAt);
        } catch (JedisException | DataAccessException failure) {
            coverage.failed(attemptAt, failureStage);
            if (degraded.compareAndSet(false, true))
                LOG.warn("예약 시도 감지 자료를 기록하지 못했습니다. 예약 처리는 계속합니다. 유형 {}", failure.getClass().getSimpleName());
        }
    }

    private static Instant instant(long micros) {
        return Instant.ofEpochSecond(micros / 1_000_000, (micros % 1_000_000) * 1_000);
    }
}
