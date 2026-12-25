package io.github.dornol.webkit.web.logging;

import java.io.IOException;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/** Logs the calls of RestClient and RestTemplate. */
final class ClientLoggingInterceptor implements ClientHttpRequestInterceptor {

    private final ClientLog log;

    ClientLoggingInterceptor(ClientLog log) {
        this.log = log;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (log.isExcluded(request.getURI())) {
            return execution.execute(request, body);
        }
        long start = System.nanoTime();
        try {
            ClientHttpResponse response = execution.execute(request, body);
            log.write(request.getMethod(), request.getURI(), start, response.getStatusCode().value(), null);
            return response;
        }
        catch (IOException | RuntimeException ex) {
            log.write(request.getMethod(), request.getURI(), start, null, ex);
            throw ex;
        }
    }
}
