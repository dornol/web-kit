package io.github.dornol.webkit.mvc;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * Answers denied access with a problem response.
 *
 * <p>A delegate decides the status and headers such as {@code WWW-Authenticate}; this class adds the body. Delegates
 * that redirect or forward to a page are not supported.
 */
public final class ProblemAccessDeniedHandler implements AccessDeniedHandler {

    private final ProblemResponseWriter writer;
    private final @Nullable AccessDeniedHandler delegate;

    /**
     * Creates a handler that answers 403.
     *
     * @param writer the writer provided by web-kit
     */
    public ProblemAccessDeniedHandler(ProblemResponseWriter writer) {
        this(writer, null);
    }

    /**
     * Creates a handler that takes the status and headers from the delegate.
     *
     * @param writer the writer provided by web-kit
     * @param delegate the handler to ask first, may be {@code null}
     */
    public ProblemAccessDeniedHandler(ProblemResponseWriter writer, @Nullable AccessDeniedHandler delegate) {
        this.writer = writer;
        this.delegate = delegate;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
            throws IOException, ServletException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(HttpStatus.FORBIDDEN.value());
        if (delegate != null) {
            delegate.handle(request, new StatusOnlyResponse(response), exception);
        }
        if (!response.isCommitted()) {
            writer.write(request, response, HttpStatusCode.valueOf(response.getStatus()), exception);
        }
    }
}
