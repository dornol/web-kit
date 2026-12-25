package io.github.dornol.webkit.mvc.guard;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.web.guard.RateLimit;
import io.github.dornol.webkit.web.guard.RateLimitStore;
import io.github.dornol.webkit.web.guard.RateLimitStoreAutoConfiguration;
import io.github.dornol.webkit.web.guard.RateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class RateLimitStoreSelectionTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner().withConfiguration(
            AutoConfigurations.of(RateLimitAutoConfiguration.class, RateLimitStoreAutoConfiguration.class,
                    WebMvcAutoConfiguration.class, DataRedisAutoConfiguration.class));

    private static String nameOfStore(RateLimitStore store) {
        return store.getClass().getSimpleName();
    }

    @Test
    void usesRedisUnlessToldOtherwise() {
        runner.run(context -> assertThat(nameOfStore(context.getBean(RateLimitStore.class)))
                .isEqualTo("RedisRateLimitStore"));
        runner.withPropertyValues("web-kit.guard.rate-limit.store=memory")
                .run(context -> assertThat(nameOfStore(context.getBean(RateLimitStore.class)))
                        .isEqualTo("MemoryRateLimitStore"));
        RateLimitStore own = (key, per) -> new RateLimitStore.Usage(1, per);
        runner.withBean(RateLimitStore.class, () -> own)
                .run(context -> assertThat(context.getBean(RateLimitStore.class)).isSameAs(own));
    }

    @Test
    void withoutStoreOnlyApplicationsThatNeedItFail() {
        var withoutRedis = runner.withClassLoader(new FilteredClassLoader("org.springframework.data.redis"));

        withoutRedis.run(context -> assertThat(context).hasNotFailed().hasSingleBean(RateLimiter.class));
        withoutRedis.withBean(Limited.class).run(context -> assertThat(context).hasFailed()
                .getFailure().hasMessageContaining("@RateLimit on").hasMessageContaining("needs a store"));
    }

    @Test
    void mistakesInTheAnnotationShowAtStartup() {
        runner.withBean(NoTime.class).run(context -> assertThat(context).hasFailed()
                .getFailure().hasMessageContaining("needs at least 1 request and 1 second"));
        runner.withBean(NotATime.class).run(context -> assertThat(context).hasFailed());
    }

    @Test
    void canBeTurnedOffWithTheRest() {
        runner.withPropertyValues("web-kit.enabled=false").withBean(Limited.class)
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(RateLimiter.class));
    }

    @RestController
    static class Limited {

        @RateLimit(requests = 1, per = "1m")
        @GetMapping("/")
        void limited() {
        }
    }

    @RestController
    static class NoTime {

        /** Without a unit, Spring Boot reads milliseconds. */
        @RateLimit(requests = 1, per = "60")
        @GetMapping("/")
        void limited() {
        }
    }

    @RestController
    static class NotATime {

        @RateLimit(requests = 1, per = "often")
        @GetMapping("/")
        void limited() {
        }
    }
}
