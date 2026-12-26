package io.github.dornol.webkit.web.guard;

import java.time.Duration;
import java.util.List;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/** Counts for all servers that use the same Redis. */
final class RedisRateLimitStore implements RateLimitStore {

    /** Returns both values in one text, because a script has only one result. */
    private static final RedisScript<String> ADD = RedisScript.of("""
            local count = redis.call('incr', KEYS[1])
            local remaining = redis.call('pttl', KEYS[1])
            if remaining < 0 then
              redis.call('pexpire', KEYS[1], ARGV[1])
              remaining = ARGV[1]
            end
            return count .. ' ' .. remaining""", String.class);

    private final StringRedisTemplate redis;

    /** Uses its own template, so that customized ones of the application do not matter. */
    RedisRateLimitStore(RedisConnectionFactory connectionFactory) {
        this.redis = new StringRedisTemplate(connectionFactory);
    }

    // Spring declares the result as never null, but passes on whatever Redis returns.
    @SuppressWarnings("ConstantValue")
    @Override
    public Usage add(String key, Duration per) {
        String result = redis.execute(ADD, List.of(key), Long.toString(per.toMillis()));
        if (result == null) {
            throw new IllegalStateException("Redis did not count the request");
        }
        String[] values = result.split(" ");
        return new Usage(Long.parseLong(values[0]), Duration.ofMillis(Long.parseLong(values[1])));
    }
}
