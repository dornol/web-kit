package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Uses real tracing and a real server, so the order of the filters is the real one. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"web-kit.trace-id.header-name=X-Request-Trace", "web-kit.request-logging.enabled=true"})
@ExtendWith(OutputCaptureExtension.class)
class TracingTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @LocalServerPort
    int port;

    @ParameterizedTest
    @CsvSource({"/open/ok, 200", "/open/fail, 500", "/open/missing, 404", "/secured, 401",
            "/open/filter, 500", "/secured/filter, 500"})
    void headerAndBodyCarryTheTraceIdOfTheRequest(String path, int status, CapturedOutput output) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01").build();

        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(status);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(output.getAll().lines()
                .filter(line -> line.contains("GET " + path + " " + status)))
                .singleElement().asString().contains(TRACE_ID));
        assertThat(response.headers().allValues("X-Request-Trace")).containsExactly(TRACE_ID);
        if (status != 200) {
            assertThat(response.headers().firstValue("Content-Type").orElseThrow())
                    .startsWith("application/problem+json");
            assertThat(response.body()).contains("\"instance\":\"" + path + "\"");
            assertThat(response.body()).contains("\"traceId\":\"" + TRACE_ID + "\"");
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {
        /** Fails before Spring Security and Spring MVC see the request. */
        @Bean
        FilterRegistrationBean<Filter> failingFilter() {
            var registration = new FilterRegistrationBean<Filter>((request, response, chain) -> {
                if (((HttpServletRequest) request).getRequestURI().endsWith("/filter")) {
                    throw new IllegalStateException();
                }
                chain.doFilter(request, response);
            });
            registration.setOrder(-200);
            return registration;
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http, AuthenticationEntryPoint entryPoint) throws Exception {
            return http
                    .authorizeHttpRequests(requests -> requests
                            .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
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
        String fail() {
            throw new IllegalStateException();
        }
    }
}
