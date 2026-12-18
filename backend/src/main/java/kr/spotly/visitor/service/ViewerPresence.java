package kr.spotly.visitor.service;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.spotly.visitor.config.VisitorRedis;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import redis.clients.jedis.exceptions.JedisException;

@Service
@RequiredArgsConstructor
public class ViewerPresence {
    private static final String RECENT_INDEX = "spotly:recent:active";
    private static final String WINDOW_SECONDS = Long.toString(Duration.ofDays(7).toSeconds());
    private static final int READ_BATCH_SIZE = 128;

    // Redis의 시계로 정리·갱신·집계를 하나의 연산으로 처리한다.
    private static final String HEARTBEAT = """
            local now = tonumber(redis.call('TIME')[1])
            redis.call('ZREMRANGEBYSCORE',KEYS[1],'-inf',now-60)
            redis.call('ZADD',KEYS[1],now,ARGV[1])
            redis.call('EXPIRE',KEYS[1],60)
            if KEYS[2] then
                local window = tonumber(ARGV[2])
                redis.call('ZREMRANGEBYSCORE',KEYS[2],'-inf',now-window)
                if redis.call('ZADD',KEYS[2],'NX',now,ARGV[1]) == 1 then
                    redis.call('EXPIRE',KEYS[2],window)
                    redis.call('ZREMRANGEBYSCORE',KEYS[3],'-inf',now-window)
                    redis.call('ZADD',KEYS[3],now,ARGV[3])
                    redis.call('EXPIRE',KEYS[3],window)
                end
            end
            return redis.call('ZCARD',KEYS[1])
            """;
    private static final String ACTIVE_EVENTS = """
            local cutoff = tonumber(redis.call('TIME')[1]) - tonumber(ARGV[1])
            redis.call('ZREMRANGEBYSCORE',KEYS[1],'-inf',cutoff)
            return redis.call('ZRANGE',KEYS[1],0,-1)
            """;
    private static final String READ_RECENT = """
            local cutoff = tonumber(redis.call('TIME')[1]) - tonumber(ARGV[1])
            local counts = {}
            for i,key in ipairs(KEYS) do
                counts[i] = redis.call('ZCOUNT',key,'(' .. cutoff,'+inf')
            end
            return counts
            """;

    private final VisitorRedis connections;

    public long touch(long event, UUID session, boolean opened) {
        String viewers = "spotly:viewers:" + event;
        var keys = opened ? List.of(viewers, recentKey(event), RECENT_INDEX) : List.of(viewers);
        try (var redis = connections.connection()) {
            return (long) redis.eval(HEARTBEAT, keys, List.of(session.toString(), WINDOW_SECONDS, Long.toString(event)));
        } catch (JedisException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    public Map<Long,Long> recentCounts() {
        Map<Long,Long> counts = new HashMap<>();
        try (var redis = connections.connection()) {
            var active = (List<?>) redis.eval(ACTIVE_EVENTS, List.of(RECENT_INDEX), List.of(WINDOW_SECONDS));
            for (int offset = 0; offset < active.size(); offset += READ_BATCH_SIZE) {
                var batch = active.subList(offset, Math.min(offset + READ_BATCH_SIZE, active.size()));
                var ids = batch.stream().map(id -> Long.valueOf((String) id)).toList();
                var keys = ids.stream().map(ViewerPresence::recentKey).toList();
                var results = (List<?>) redis.eval(READ_RECENT, keys, List.of(WINDOW_SECONDS));
                for (int i = 0; i < ids.size(); i++) {
                    long count = (long) results.get(i);
                    if (count > 0) counts.put(ids.get(i), count);
                }
            }
            return counts;
        } catch (JedisException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private static String recentKey(long event) {
        return "spotly:recent:" + event;
    }
}
