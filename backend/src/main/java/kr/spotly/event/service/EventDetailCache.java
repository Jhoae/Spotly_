package kr.spotly.event.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;
import kr.spotly.event.dto.EventDetail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.exceptions.JedisException;
import redis.clients.jedis.params.SetParams;

@Component
public class EventDetailCache implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(EventDetailCache.class);
    private static final JsonMapper JSON = JsonMapper.builder().addModule(new JavaTimeModule()).build();
    private static final int TTL_SECONDS = 30;
    private static final int REDIS_TIMEOUT_MS = 150;
    private static final String LOADING = "loading:";
    // DB 조회 중 커밋으로 키가 지워지면 이전 요청이 오래된 상세를 다시 채우지 못하게 한다.
    private static final String REPLACE_IF_CURRENT = """
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            if ARGV[2] == '' then return redis.call('DEL', KEYS[1]) end
            redis.call('SET', KEYS[1], ARGV[2], 'KEEPTTL')
            return 1
            """;

    private final JedisPool pool;
    private final AtomicBoolean unavailable = new AtomicBoolean();
    // 재기동 직전 또는 Redis 단절 중 커밋된 변경은 캐시 삭제에 실패했을 수 있다.
    private final AtomicReference<Recovery> recovery = new AtomicReference<>(new Recovery());

    private static final class Recovery {
        private final long started = System.nanoTime();
        private final HashSet<Long> reset = new HashSet<>();

        boolean expired() {
            return System.nanoTime() - started >= TimeUnit.SECONDS.toNanos(TTL_SECONDS);
        }

        synchronized boolean needsReset(long id) {
            return !reset.contains(id);
        }

        synchronized void remember(long id) {
            // 메모리 상한을 넘은 행사는 한 번 더 DB에서 읽어도 안전하다.
            if (reset.size() < 4096) reset.add(id);
        }
    }

    @Autowired
    public EventDetailCache(@Value("${spring.data.redis.host:}") String host,
                            @Value("${spring.data.redis.port:6379}") int port,
                            @Value("${spotly.event.detail-cache.enabled:false}") boolean enabled) {
        this(enabled ? host : "", port);
    }

    public EventDetailCache(String host, int port) {
        if (host.isBlank()) {
            pool = null;
            return;
        }
        var poolConfig = new JedisPoolConfig();
        poolConfig.setMaxTotal(8);
        poolConfig.setBlockWhenExhausted(false);
        var client = DefaultJedisClientConfig.builder().connectionTimeoutMillis(REDIS_TIMEOUT_MS)
                .socketTimeoutMillis(REDIS_TIMEOUT_MS).build();
        pool = new JedisPool(poolConfig, new HostAndPort(host, port), client);
    }

    public Optional<EventDetail> find(long id, Supplier<Optional<EventDetail>> readDatabase,
                                      Predicate<EventDetail> matchesPublishedFields) {
        if (pool == null || TransactionSynchronizationManager.isActualTransactionActive()) {
            return readDatabase.get();
        }
        String key = key(id);
        String marker = LOADING + UUID.randomUUID();
        String previous;
        try (var redis = pool.getResource()) {
            Recovery window = recovery.get();
            if (window != null && window.expired()) {
                recovery.compareAndSet(window, null);
                window = recovery.get();
            }
            if (window != null && window.needsReset(id)) {
                // 이전 값과 적재 중 표시를 원자적으로 교체한 뒤에만 이 키를 다시 신뢰한다.
                redis.set(key, marker, SetParams.setParams().ex(TTL_SECONDS));
                window.remember(id);
                previous = null;
            } else {
                previous = redis.setGet(key, marker, SetParams.setParams().nx().ex(TTL_SECONDS));
            }
            unavailable.set(false);
        } catch (JedisException ex) {
            reportUnavailable(ex);
            return readDatabase.get();
        }
        String expected = marker;
        if (previous != null) {
            if (previous.startsWith(LOADING)) return readDatabase.get();
            EventDetail cached = null;
            try {
                cached = JSON.readValue(previous, EventDetail.class);
            } catch (JsonProcessingException ex) {
                LOG.warn("저장된 행사 상세를 읽을 수 없어 PostgreSQL에서 조회합니다. 행사 ID {}", id);
            }
            // 다른 수집기의 삭제 실패를 이 JVM이 관찰하지 못해도 공개값을 확인한다.
            if (cached != null && cached.id() == id && cached.sources() != null && matchesPublishedFields.test(cached)) {
                return Optional.of(cached);
            }
            expected = previous;
        }
        Optional<EventDetail> detail;
        try {
            detail = readDatabase.get();
        } catch (RuntimeException ex) {
            if (previous == null) replaceIfCurrent(key, marker, "");
            throw ex;
        }
        try {
            String value = detail.isPresent() ? JSON.writeValueAsString(detail.get()) : "";
            replaceIfCurrent(key, expected, value);
        } catch (JsonProcessingException ex) {
            LOG.warn("행사 상세를 캐시에 기록할 수 없습니다. 행사 ID {}", id);
        }
        return detail;
    }

    public void evictAfterCommit(long id) {
        if (pool == null) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try (var redis = pool.getResource()) {
                    redis.del(key(id));
                    unavailable.set(false);
                } catch (JedisException ex) {
                    reportUnavailable(ex);
                }
            }
        });
    }

    private void replaceIfCurrent(String key, String expected, String replacement) {
        try (var redis = pool.getResource()) {
            redis.eval(REPLACE_IF_CURRENT, List.of(key), List.of(expected, replacement));
        } catch (JedisException ex) {
            reportUnavailable(ex);
        }
    }

    private static String key(long id) {
        return "spotly:event-detail:v1:" + id;
    }

    private void reportUnavailable(JedisException ex) {
        recovery.set(new Recovery());
        if (unavailable.compareAndSet(false, true)) {
            LOG.warn("행사 상세 캐시를 사용할 수 없습니다. PostgreSQL 조회를 계속합니다. ({})",
                    ex.getClass().getSimpleName());
        }
    }

    @Override
    public void close() {
        if (pool != null) {
            pool.close();
        }
    }
}
