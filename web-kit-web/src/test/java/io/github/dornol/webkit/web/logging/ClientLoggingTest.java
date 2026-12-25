package io.github.dornol.webkit.web.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webclient.autoconfigure.WebClientAutoConfiguration;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

@ExtendWith(OutputCaptureExtension.class)
class ClientLoggingTest {

    static HttpServer server;
    static String url;

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withConfiguration(
            AutoConfigurations.of(ClientLoggingAutoConfiguration.class, RestClientAutoConfiguration.class,
                    RestTemplateAutoConfiguration.class, WebClientAutoConfiguration.class));

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            boolean found = !exchange.getRequestURI().getPath().equals("/missing");
            exchange.sendResponseHeaders(found ? 200 : 404, 2);
            exchange.getResponseBody().write("ok".getBytes());
            exchange.close();
        });
        server.start();
        url = "http://localhost:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    private ApplicationContextRunner enabled() {
        return runner.withPropertyValues("web-kit.client-logging.enabled=true");
    }

    @Test
    void logsCallsWithoutTheQuery(CapturedOutput output) {
        enabled().run(context -> {
            RestClient client = context.getBean(RestClient.Builder.class).build();

            assertThat(client.get().uri(url + "/v1/pay?key=secret").retrieve().body(String.class)).isEqualTo("ok");
            assertThatThrownBy(() -> client.post().uri(url + "/missing").body("secret").retrieve().toBodilessEntity())
                    .isInstanceOf(HttpClientErrorException.class);
            context.getBean(RestTemplateBuilder.class).build().getForObject(url + "/template", String.class);
        });

        assertThat(output).containsPattern("INFO .*Call GET " + url + "/v1/pay 200 \\d+ms")
                .containsPattern("INFO .*Call POST " + url + "/missing 404 \\d+ms")
                .containsOnlyOnce("Call GET " + url + "/template 200")
                .doesNotContain("secret");
    }

    @Test
    void failedAndSlowCallsAreWarnings(CapturedOutput output) {
        enabled().withPropertyValues("web-kit.client-logging.slow-threshold=0ms").run(context -> {
            RestClient client = context.getBean(RestClient.Builder.class).build();

            client.get().uri(url + "/slow").retrieve().toBodilessEntity();
            assertThatThrownBy(() -> client.get().uri("http://localhost:1/down?key=secret").retrieve()
                    .toBodilessEntity()).isInstanceOf(ResourceAccessException.class);
        });

        assertThat(output).containsPattern("WARN .*Call GET " + url + "/slow 200 \\d+ms")
                .containsPattern("WARN .*Call GET http://localhost:1/down failed \\d+ms error=\\w*ConnectException")
                .doesNotContain("secret");
    }

    @Test
    void excludedHostsAreNotLogged(CapturedOutput output) {
        enabled().withPropertyValues("web-kit.client-logging.exclude-hosts=example.com,LOCALHOST").run(context ->
                context.getBean(RestClient.Builder.class).build().get().uri(url + "/secret").retrieve()
                        .toBodilessEntity());

        assertThat(output).doesNotContain("Call GET");
    }

    @Test
    void webClientFollowsTheSameRules(CapturedOutput output) {
        enabled().run(context -> context.getBean(WebClient.Builder.class).build().get().uri(url + "/v1/pay?key=secret")
                .retrieve().toBodilessEntity().block());
        assertThat(output).containsPattern("INFO .*Call GET " + url + "/v1/pay 200 \\d+ms").doesNotContain("secret");

        enabled().withPropertyValues("web-kit.client-logging.exclude-hosts=localhost").run(context ->
                context.getBean(WebClient.Builder.class).build().get().uri(url + "/hidden").retrieve()
                        .toBodilessEntity().block());
        assertThat(output).doesNotContain("/hidden");
    }

    @Test
    void isOffByDefaultAndStartsWithoutTheClient() {
        runner.run(context -> assertThat(context).doesNotHaveBean(ClientLoggingAutoConfiguration.class));
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(ClientLoggingAutoConfiguration.class))
                .withPropertyValues("web-kit.client-logging.enabled=true")
                .withClassLoader(new FilteredClassLoader("org.springframework.boot.restclient",
                        "org.springframework.boot.webclient", "org.springframework.web.reactive", "reactor"))
                .run(context -> assertThat(context).hasNotFailed()
                        .doesNotHaveBean("webKitRestClientLogging").doesNotHaveBean("webKitWebClientLogging"));
    }
}
