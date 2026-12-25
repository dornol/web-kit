package io.github.dornol.webkit.web.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ReactorClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

class RemoteCallErrorsTest {

    /** Spring Boot picks this client if Reactor Netty is there, which is the case in every WebFlux application. */
    @Test
    void recognizesTimeoutsOfReactorNetty() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            var factory = new ReactorClientHttpRequestFactory();
            factory.setReadTimeout(Duration.ofMillis(200));
            RestClient client = RestClient.builder().requestFactory(factory).build();

            RestClientException ex = catchThrowableOfType(RestClientException.class, () -> client.get()
                    .uri("http://localhost:" + silent.getLocalPort()).retrieve().toBodilessEntity());

            assertThat(RemoteCallErrors.status(ex)).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
        }
    }
}
