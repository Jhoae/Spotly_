package kr.spotly.visitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.exceptions.JedisConnectionException;

@Component
public class VisitorRedis implements AutoCloseable {
    public static final int MAX_CONNECTIONS = 16;
    private final JedisPool pool;

    public VisitorRedis(@Value("${spring.data.redis.host:}") String host,
                        @Value("${spring.data.redis.port:6379}") int port) {
        var config = new JedisPoolConfig();
        config.setMaxTotal(MAX_CONNECTIONS);
        config.setMaxIdle(MAX_CONNECTIONS);
        config.setMaxWait(java.time.Duration.ofMillis(100));
        pool = host.isBlank() ? null : new JedisPool(config, new HostAndPort(host, port),
                DefaultJedisClientConfig.builder().connectionTimeoutMillis(350).socketTimeoutMillis(350).build());
    }

    public Jedis connection() {
        if (pool == null) throw new JedisConnectionException("방문자 Redis 연결 설정이 없습니다.");
        return pool.getResource();
    }

    public void close() {
        if (pool != null) pool.close();
    }
}
