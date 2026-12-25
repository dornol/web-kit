package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest
@AutoConfigureMockMvc
class ErrorMetricsTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    MeterRegistry registry;

    private double count(String code, String status) {
        var counter = registry.find("web-kit.errors").tags("code", code, "status", status).counter();
        return counter != null ? counter.count() : 0;
    }

    @Test
    void countsErrorsByCodeAndStatus() throws Exception {
        mvc.perform(get("/open/fail"));
        mvc.perform(get("/open/fail"));
        mvc.perform(get("/open/missing"));
        mvc.perform(get("/secured"));
        mvc.perform(get("/open/ok"));

        assertThat(count("INTERNAL_ERROR", "500")).isEqualTo(2);
        assertThat(count("NOT_FOUND", "404")).isEqualTo(1);
        assertThat(count("UNAUTHORIZED", "401")).isEqualTo(1);
        assertThat(registry.find("web-kit.errors").counters()).hasSize(3);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http, AuthenticationEntryPoint entryPoint) throws Exception {
            return http
                    .authorizeHttpRequests(requests -> requests
                            .requestMatchers("/open/**").permitAll().anyRequest().authenticated())
                    .exceptionHandling(handling -> handling.authenticationEntryPoint(entryPoint)).build();
        }
    }

    @RestController
    static class TestController {

        @GetMapping("/open/ok")
        String ok() {
            return "ok";
        }

        @GetMapping("/open/fail")
        void fail() {
            throw new IllegalStateException();
        }
    }
}
