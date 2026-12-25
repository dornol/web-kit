package io.github.dornol.webkit.mvc.guard;

import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** Shares the state between all servers that use the same Redis. */
final class RedisIdempotencyStore implements IdempotencyStore {

    private static final RedisScript<Long> REPLACE = RedisScript.of("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
              redis.call('set', KEYS[1], ARGV[2], 'px', ARGV[3])
              return 1
            end
            return 0""", Long.class);

    private static final RedisScript<Long> REMOVE = RedisScript.of("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
              return redis.call('del', KEYS[1])
            end
            return 0""", Long.class);

    private final StringRedisTemplate redis;

    /** Uses its own template, so that customized ones of the application do not matter. */
    RedisIdempotencyStore(RedisConnectionFactory connectionFactory) {
        this.redis = new StringRedisTemplate(connectionFactory);
    }

    @Override
    public @Nullable String putIfAbsent(String key, String value, Duration ttl) {
        // The value may expire between the two commands. Then the key is free again.
        for (int attempt = 0; attempt < 3; attempt++) {
            if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, value, ttl))) {
                return null;
            }
            String existing = redis.opsForValue().get(key);
            if (existing != null) {
                return existing;
            }
        }
        throw new IllegalStateException("Could neither store nor read the key");
    }

    @Override
    public boolean replace(String key, String expected, String value, Duration ttl) {
        Long replaced = redis.execute(REPLACE, List.of(key), expected, value, Long.toString(ttl.toMillis()));
        return Long.valueOf(1).equals(replaced);
    }

    @Override
    public void remove(String key, String expected) {
        redis.execute(REMOVE, List.of(key), expected);
    }
}
