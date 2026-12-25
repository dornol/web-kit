package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.web.internal.HtmlPreference;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ProblemDetail;

/**
 * Sends browsers to the error page instead of answering with JSON, if the application wants that. The page is rendered
 * by {@link ProblemErrorController}, which passes the problem on to the template.
 */
final class HtmlErrors {

    private static final String PROBLEM_ATTRIBUTE = HtmlErrors.class.getName() + ".PROBLEM";

    private final boolean enabled;

    HtmlErrors(boolean enabled) {
        this.enabled = enabled;
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean isWantedBy(HttpServletRequest request) {
        return enabled && HtmlPreference.isIn(Collections.list(request.getHeaders(HttpHeaders.ACCEPT)));
    }

    /** Ends the response. The container dispatches to the error page next. */
    void send(HttpServletRequest request, HttpServletResponse response, ProblemDetail problem) throws IOException {
        setProblem(request, problem);
        response.sendError(problem.getStatus());
    }

    static void setProblem(HttpServletRequest request, ProblemDetail problem) {
        request.setAttribute(PROBLEM_ATTRIBUTE, problem);
    }

    static @Nullable ProblemDetail problem(HttpServletRequest request) {
        return request.getAttribute(PROBLEM_ATTRIBUTE) instanceof ProblemDetail problem ? problem : null;
    }
}
