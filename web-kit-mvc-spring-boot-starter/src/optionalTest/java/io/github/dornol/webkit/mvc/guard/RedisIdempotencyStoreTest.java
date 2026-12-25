package io.github.dornol.webkit.mvc.guard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class RedisIdempotencyStoreTest {

    private static final Duration TTL = Duration.ofSeconds(30);

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static LettuceConnectionFactory connections;

    RedisIdempotencyStore store;
    StringRedisTemplate redis;

    @BeforeAll
    static void connect() {
        connections = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        connections.afterPropertiesSet();
        connections.start();
    }

    @AfterAll
    static void disconnect() {
        connections.destroy();
    }

    @BeforeEach
    void setUp() {
        store = new RedisIdempotencyStore(connections);
        redis = new StringRedisTemplate(connections);
        redis.delete("k");
    }

    @Test
    void keepsTheFirstValueUntilItExpires() throws Exception {
        assertThat(store.putIfAbsent("k", "a", Duration.ofMillis(200))).isNull();
        assertThat(store.putIfAbsent("k", "b", TTL)).isEqualTo("a");

        Thread.sleep(300);

        assertThat(store.putIfAbsent("k", "b", TTL)).isNull();
    }

    @Test
    void changesOnlyTheExpectedValueAndSetsTheNewTtl() {
        store.putIfAbsent("k", "a", TTL);

        assertThat(store.replace("k", "other", "b", TTL)).isFalse();
        store.remove("k", "other");
        assertThat(redis.opsForValue().get("k")).isEqualTo("a");

        assertThat(store.replace("k", "a", "b", Duration.ofHours(1))).isTrue();
        assertThat(redis.opsForValue().get("k")).isEqualTo("b");
        assertThat(redis.getExpire("k")).isBetween(3500L, 3600L);

        store.remove("k", "b");
        assertThat(redis.hasKey("k")).isFalse();
    }
}
