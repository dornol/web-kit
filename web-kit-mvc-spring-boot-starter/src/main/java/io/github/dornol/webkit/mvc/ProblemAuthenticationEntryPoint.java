package io.github.dornol.webkit.mvc;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * Answers failed authentication with a problem response.
 *
 * <p>A delegate decides the status and headers such as {@code WWW-Authenticate}; this class adds the body. Delegates
 * that redirect, for example to a login page, are not supported.
 */
public final class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ProblemResponseWriter writer;
    private final @Nullable AuthenticationEntryPoint delegate;

    /**
     * Creates an entry point that answers 401 without a {@code WWW-Authenticate} header.
     *
     * @param writer the writer provided by web-kit
     */
    public ProblemAuthenticationEntryPoint(ProblemResponseWriter writer) {
        this(writer, null);
    }

    /**
     * Creates an entry point that takes the status and headers from the delegate.
     *
     * @param writer the writer provided by web-kit
     * @param delegate the entry point to ask first, may be {@code null}
     */
    public ProblemAuthenticationEntryPoint(
            ProblemResponseWriter writer, @Nullable AuthenticationEntryPoint delegate) {
        this.writer = writer;
        this.delegate = delegate;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
            throws IOException, ServletException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        if (delegate != null) {
            delegate.commence(request, new StatusOnlyResponse(response), exception);
        }
        if (!response.isCommitted()) {
            writer.write(request, response, HttpStatusCode.valueOf(response.getStatus()), exception);
        }
    }
}
