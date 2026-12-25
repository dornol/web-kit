package com.example.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The profiles that keep the payments outside the application. */
class StoreProfilesTest {

    private static ResultActions send(MockMvc mvc, String path, String body) throws Exception {
        return mvc.perform(post(path).with(user("kim")).contentType(APPLICATION_JSON).content(body)
                .header("Idempotency-Key", "k"));
    }

    private static void payTwice(MockMvc mvc) throws Exception {
        send(mvc, "/orders", "{\"product\":\"pen\",\"quantity\":1}").andExpect(status().isCreated());
        send(mvc, "/payments", "{\"orderId\":1}").andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotency-Replayed"));
        send(mvc, "/payments", "{\"orderId\":1}").andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true")).andExpect(jsonPath("$.paid").value(true));
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles("redis")
    @Testcontainers
    class Redis {

        @Container
        static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

        @DynamicPropertySource
        static void redis(DynamicPropertyRegistry registry) {
            registry.add("REDIS_HOST", REDIS::getHost);
            registry.add("REDIS_PORT", REDIS::getFirstMappedPort);
        }

        @Test
        void keepsThePayment(@Autowired MockMvc mvc, @Autowired StringRedisTemplate redis) throws Exception {
            payTwice(mvc);
            assertThat(redis.keys("web-kit:idempotency:*")).hasSize(1);

            mvc.perform(get("/coupons/WELCOME10").with(user("kim"))).andExpect(status().isOk());
            assertThat(redis.keys("web-kit:rate-limit:*")).hasSize(1);
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles("jdbc")
    @Testcontainers
    class Jdbc {

        @Container
        static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:16-alpine");

        @DynamicPropertySource
        static void database(DynamicPropertyRegistry registry) {
            registry.add("DB_URL", DATABASE::getJdbcUrl);
            registry.add("DB_USER", DATABASE::getUsername);
            registry.add("DB_PASSWORD", DATABASE::getPassword);
        }

        @Test
        void keepsThePayment(@Autowired MockMvc mvc, @Autowired JdbcTemplate jdbc) throws Exception {
            payTwice(mvc);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM web_kit_idempotency", Integer.class)).isEqualTo(1);
        }
    }
}
