package io.github.dornol.webkit.mvc.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import io.github.dornol.webkit.web.guard.IdempotencyStore;
import io.github.dornol.webkit.web.guard.IdempotencyStoreAutoConfiguration;
import io.github.dornol.webkit.web.guard.Idempotent;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

class IdempotencyStoreSelectionTest {

    static final AtomicInteger CALLS = new AtomicInteger();

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner().withConfiguration(
            AutoConfigurations.of(IdempotencyAutoConfiguration.class,
                    IdempotencyStoreAutoConfiguration.class, WebMvcAutoConfiguration.class,
                    DataRedisAutoConfiguration.class));

    @Test
    void usesRedisByDefault() {
        runner.run(context -> assertThat(context).getBean(IdempotencyStore.class)
                .extracting(IdempotencyStoreSelectionTest::type).isEqualTo("RedisIdempotencyStore"));
    }

    @Test
    void usesMemoryOnlyOnRequest() {
        runner.withPropertyValues("web-kit.guard.idempotency.store=memory")
                .run(context -> assertThat(context).getBean(IdempotencyStore.class)
                        .extracting(IdempotencyStoreSelectionTest::type).isEqualTo("MemoryIdempotencyStore"));
    }

    @Test
    void usesTheDatabaseOnlyOnRequest() {
        var database = runner.withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class))
                .withPropertyValues("web-kit.guard.idempotency.store=jdbc", "spring.datasource.name=${random.uuid}");

        database.run(context -> assertThat(context).hasFailed().getFailure()
                .hasMessageContaining("needs the table web_kit_idempotency"));
        database.withBean(TableInitializer.class)
                .run(context -> assertThat(context).hasNotFailed().getBean(IdempotencyStore.class)
                        .extracting(IdempotencyStoreSelectionTest::type).isEqualTo("JdbcIdempotencyStore"));
    }

    @Test
    void storeOfTheApplicationWins() {
        runner.withBean(BrokenStore.class).run(context -> assertThat(context).getBean(IdempotencyStore.class)
                .isInstanceOf(BrokenStore.class));
    }

    @Test
    void withoutStoreOnlyApplicationsThatNeedItFail() {
        var withoutRedis = runner.withClassLoader(new FilteredClassLoader("org.springframework.data.redis"));

        withoutRedis.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(IdempotencyStore.class));
        withoutRedis.withBean(TestController.class).run(context -> assertThat(context).hasFailed()
                .getFailure().hasMessageContaining("needs a store"));
    }

    @Test
    void rejectsUselessDurations() {
        runner.withPropertyValues("web-kit.guard.idempotency.ttl=0s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Nested
    @SpringBootTest(classes = App.class, properties = {"spring.data.redis.host=localhost", "spring.data.redis.port=1",
            "springdoc.api-docs.enabled=true"})
    @AutoConfigureMockMvc(addFilters = true)
    @ExtendWith(OutputCaptureExtension.class)
    class RedisIsDown {

        @Test
        void rejectsWithoutProcessing(@Autowired MockMvc mvc, CapturedOutput output) throws Exception {
            CALLS.set(0);
            var response = mvc.perform(post("/count").header("Idempotency-Key", "k")
                    .with(user("kim")).with(csrf())).andReturn().getResponse();

            assertThat(response.getStatus()).isEqualTo(503);
            assertThat(response.getContentAsString()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
            assertThat(CALLS).hasValue(0);
            assertThat(output).contains("RedisConnectionFailureException");
        }

        @Test
        void documentHasTheHeader(@Autowired MockMvc mvc) throws Exception {
            String document = mvc.perform(get("/v3/api-docs").with(user("kim")))
                    .andReturn().getResponse().getContentAsString();

            List<String> names = JsonPath.read(document, "$.paths['/count'].post.parameters[?(@.in=='header')].name");
            assertThat(names).containsExactly("Idempotency-Key");
            assertThat(JsonPath.<List<String>>read(document, "$.paths['/count'].post.parameters[*].schema.type"))
                    .containsExactly("string");
        }
    }

    @Nested
    @SpringBootTest(classes = App.class)
    @Import(FailsAfterwards.class)
    @AutoConfigureMockMvc(addFilters = true)
    @ExtendWith(OutputCaptureExtension.class)
    class StoreFailsAfterwards {

        @Test
        void clientStillGetsTheResponse(@Autowired MockMvc mvc, CapturedOutput output) throws Exception {
            CALLS.set(0);
            var response = mvc.perform(post("/count").header("Idempotency-Key", "k")
                    .with(user("kim")).with(csrf())).andReturn().getResponse();

            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(response.getContentAsString()).isEqualTo("1");
            assertThat(output).contains("Could not store the response of an idempotent request");
        }
    }

    /** The classes are not visible here. */
    private static String type(IdempotencyStore store) {
        return store.getClass().getSimpleName();
    }

    /** Stands for Flyway or Liquibase. */
    static class TableInitializer {

        TableInitializer(DataSource dataSource) {
            new JdbcTemplate(dataSource).execute("CREATE TABLE web_kit_idempotency (id varchar(255) PRIMARY KEY, "
                    + "content text NOT NULL, expires_at bigint NOT NULL)");
        }
    }

    @Nested
    @SpringBootTest(classes = App.class, properties = {"web-kit.guard.idempotency.store=jdbc",
            "spring.datasource.name=${random.uuid}"})
    @Import(TableInitializer.class)
    @AutoConfigureMockMvc(addFilters = true)
    class Database {

        @Test
        void repeatedRequestGetsTheStoredResponse(@Autowired MockMvc mvc) throws Exception {
            CALLS.set(0);
            for (int i = 0; i < 2; i++) {
                var response = mvc.perform(post("/count").header("Idempotency-Key", "k")
                        .with(user("kim")).with(csrf())).andReturn().getResponse();
                assertThat(response.getContentAsString()).isEqualTo("1");
                assertThat(response.getHeader("Idempotency-Replayed")).isEqualTo(i == 0 ? null : "true");
            }
        }
    }

    static class BrokenStore implements IdempotencyStore {

        @Override
        public @Nullable String putIfAbsent(String key, String value, Duration ttl) {
            throw new IllegalStateException("down");
        }

        @Override
        public boolean replace(String key, String expected, String value, Duration ttl) {
            throw new IllegalStateException("down");
        }

        @Override
        public void remove(String key, String expected) {
            throw new IllegalStateException("down");
        }
    }

    static class FailsAfterwards extends BrokenStore {

        @Override
        public @Nullable String putIfAbsent(String key, String value, Duration ttl) {
            return null;
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {
    }

    @RestController
    static class TestController {

        @Idempotent
        @PostMapping("/count")
        String count() {
            return Integer.toString(CALLS.incrementAndGet());
        }
    }
}
