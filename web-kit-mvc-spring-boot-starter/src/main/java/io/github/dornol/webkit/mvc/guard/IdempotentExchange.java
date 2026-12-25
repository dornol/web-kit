package io.github.dornol.webkit.mvc.guard;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Wrappers around a request and its response that do nothing until the interceptor has found an {@link Idempotent}
 * method.
 */
final class IdempotentExchange {

    /** Belong to the connection or to one client, or are written again for every response. */
    private static final Set<String> NOT_STORED = Set.of(
            "set-cookie", "content-type", "content-length", "transfer-encoding", "connection", "date");

    private final HttpServletRequestWrapper request;
    private final Response response;
    private @Nullable Claim claim;

    IdempotentExchange(HttpServletRequest request, HttpServletResponse response) {
        this.request = new HttpServletRequestWrapper(request);
        this.response = new Response(response);
    }

    HttpServletRequest request() {
        return request;
    }

    HttpServletResponse response() {
        return response;
    }

    /** Reads the body, and lets the controller read it again. */
    byte[] readBody() throws IOException {
        byte[] body = request.getInputStream().readAllBytes();
        request.setRequest(new BufferedRequest((HttpServletRequest) request.getRequest(), body));
        return body;
    }

    /** Holds the response back from now on. */
    void start(Claim claim) {
        this.claim = claim;
        response.headersBefore.addAll(lowerCase(response.getHeaderNames()));
        response.buffer = new ContentCachingResponseWrapper((HttpServletResponse) response.getResponse());
        response.setResponse(response.buffer);
    }

    /** The claim of the request, or {@code null} if it does not have to be finished. */
    @Nullable Claim claim() {
        return claim;
    }

    void finished() {
        claim = null;
    }

    /** Whether the response is complete here. After sendError, the container creates another one. */
    boolean isStorable() {
        int status = response.getStatus();
        boolean temporary = status >= 500 || status == 408 || status == 425 || status == 429;
        return !temporary && !response.sendErrorCalled;
    }

    StoredResponse toStoredResponse(String fingerprint) {
        List<StoredResponse.Header> headers = new ArrayList<>();
        if (response.getContentType() != null) {
            headers.add(new StoredResponse.Header("Content-Type", response.getContentType()));
        }
        for (String name : new HashSet<>(response.getHeaderNames())) {
            String lowerCase = name.toLowerCase(Locale.ROOT);
            // Filters and interceptors in front add their headers to repeated responses themselves.
            if (!NOT_STORED.contains(lowerCase) && !response.headersBefore.contains(lowerCase)) {
                response.getHeaders(name).forEach(value -> headers.add(new StoredResponse.Header(name, value)));
            }
        }
        byte[] body = response.buffer != null ? response.buffer.getContentAsByteArray() : new byte[0];
        return new StoredResponse(fingerprint, response.getStatus(), headers, body);
    }

    void sendResponse() throws IOException {
        if (response.buffer != null) {
            response.buffer.copyBodyToResponse();
        }
    }

    private static List<String> lowerCase(Iterable<String> names) {
        List<String> result = new ArrayList<>();
        names.forEach(name -> result.add(name.toLowerCase(Locale.ROOT)));
        return result;
    }

    /** The right to process a request. {@code mark} is the value in the store. */
    record Claim(String key, String fingerprint, String mark) {
    }

    private static final class Response extends HttpServletResponseWrapper {

        private final Set<String> headersBefore = new HashSet<>();
        private @Nullable ContentCachingResponseWrapper buffer;
        private boolean sendErrorCalled;

        Response(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void sendError(int status) throws IOException {
            super.sendError(status);
            sendErrorCalled = true;
        }

        @Override
        public void sendError(int status, String message) throws IOException {
            super.sendError(status, message);
            sendErrorCalled = true;
        }
    }

    private static final class BufferedRequest extends HttpServletRequestWrapper {

        private final ServletInputStream body;
        private @Nullable BufferedReader reader;

        BufferedRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = new BufferedInputStream(body);
        }

        @Override
        public ServletInputStream getInputStream() {
            return body;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            if (reader == null) {
                String encoding = getCharacterEncoding();
                reader = new BufferedReader(new InputStreamReader(
                        body, encoding != null ? encoding : StandardCharsets.ISO_8859_1.name()));
            }
            return reader;
        }
    }

    private static final class BufferedInputStream extends ServletInputStream {

        private final ByteArrayInputStream source;

        BufferedInputStream(byte[] body) {
            this.source = new ByteArrayInputStream(body);
        }

        @Override
        public int read() {
            return source.read();
        }

        @Override
        public int read(byte[] target, int offset, int length) {
            return source.read(target, offset, length);
        }

        @Override
        public int available() {
            return source.available();
        }

        @Override
        public boolean isFinished() {
            return source.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
            throw new UnsupportedOperationException("The body has already been read");
        }
    }
}
