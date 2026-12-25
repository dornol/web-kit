package io.github.dornol.webkit.web.guard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.stream.IntStream;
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
class RedisRateLimitStoreTest {

    private static final Duration MINUTE = Duration.ofMinutes(1);

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static LettuceConnectionFactory connections;

    RedisRateLimitStore store;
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
        store = new RedisRateLimitStore(connections);
        redis = new StringRedisTemplate(connections);
        redis.delete("k");
    }

    @Test
    void countsUntilTheTimeOfTheFirstRequestIsOver() throws Exception {
        assertThat(store.add("k", Duration.ofMillis(500)))
                .isEqualTo(new RateLimitStore.Usage(1, Duration.ofMillis(500)));
        Thread.sleep(100);
        RateLimitStore.Usage second = store.add("k", Duration.ofMillis(500));
        assertThat(second.count()).isEqualTo(2);
        assertThat(second.remaining()).isBetween(Duration.ofMillis(1), Duration.ofMillis(400));

        Thread.sleep(500);
        assertThat(store.add("k", MINUTE).count()).isEqualTo(1);
    }

    @Test
    void counterWithoutTimeDoesNotStayForever() {
        redis.opsForValue().set("k", "7");
        assertThat(store.add("k", MINUTE)).isEqualTo(new RateLimitStore.Usage(8, MINUTE));
        assertThat(redis.getExpire("k")).isBetween(50L, 60L);
    }

    @Test
    void countsSimultaneousRequests() {
        assertThat(IntStream.range(0, 200).parallel().mapToObj(i -> store.add("k", MINUTE).count()).toList())
                .doesNotHaveDuplicates().contains(200L);
    }
}
