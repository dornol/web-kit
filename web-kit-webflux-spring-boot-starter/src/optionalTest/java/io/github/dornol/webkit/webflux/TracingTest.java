package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.MapReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** Uses real tracing and a real server, so the order of the filters is the real one. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "web-kit.trace-id.header-name=X-Request-Trace", "web-kit.request-logging.enabled=true",
        "web-kit.request-logging.include-user=true"})
@ExtendWith(OutputCaptureExtension.class)
class TracingTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @LocalServerPort
    int port;

    @Autowired
    List<ErrorReport> reports;

    @ParameterizedTest
    @CsvSource({"/open/ok, 200", "/open/fail, 500", "/open/other-thread, 500", "/open/missing, 404",
            "/secured, 401", "/open/filter, 500", "/secured/filter, 500"})
    void everythingCarriesTheTraceIdOfTheRequest(String path, int status, CapturedOutput output) throws Exception {
        reports.clear();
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
            assertThat(response.body()).contains("\"instance\":\"" + path + "\"")
                    .contains("\"traceId\":\"" + TRACE_ID + "\"");
        }
        if (status == 500) {
            assertThat(reports).extracting(ErrorReport::traceId).containsExactly(TRACE_ID);
            assertThat(output.getAll().lines().filter(line -> line.contains(" 500 INTERNAL_ERROR ")))
                    .singleElement().asString().contains(TRACE_ID);
        }
    }

    @ParameterizedTest
    @CsvSource({"/secured/ok, 200", "/secured/fail, 500"})
    void logsTheUser(String path, int status, CapturedOutput output) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Basic a2ltOnB3").build();
        assertThat(HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).statusCode())
                .isEqualTo(status);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(output)
                .containsPattern("GET " + path + " " + status + " \\d+ms user=kim"));
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        List<ErrorReport> reports() {
            return new CopyOnWriteArrayList<>();
        }

        @Bean
        ErrorReporter reporter(List<ErrorReport> reports) {
            return reports::add;
        }

        /** Fails before Spring Security and the controllers see the request. */
        @Bean
        @Order(-200)
        WebFilter failingFilter() {
            return (exchange, chain) -> exchange.getRequest().getPath().value().endsWith("/filter")
                    ? Mono.error(new IllegalStateException()) : chain.filter(exchange);
        }

        @Bean
        MapReactiveUserDetailsService users() {
            return new MapReactiveUserDetailsService(User.withUsername("kim").password("{noop}pw").build());
        }

        @Bean
        SecurityWebFilterChain chain(ServerHttpSecurity http, ServerAuthenticationEntryPoint entryPoint) {
            return http.httpBasic(Customizer.withDefaults())
                    .authorizeExchange(exchanges -> exchanges
                            .pathMatchers("/open/**").permitAll().anyExchange().authenticated())
                    .exceptionHandling(handling -> handling.authenticationEntryPoint(entryPoint)).build();
        }
    }

    @RestController
    static class TestController {

        @GetMapping({"/open/ok", "/secured/ok"})
        String ok() {
            return "ok";
        }

        @GetMapping({"/open/fail", "/secured/fail"})
        String fail() {
            throw new IllegalStateException();
        }

        @GetMapping("/open/other-thread")
        Mono<String> otherThread() {
            return Mono.<String>error(IllegalStateException::new).subscribeOn(Schedulers.boundedElastic());
        }
    }
}
