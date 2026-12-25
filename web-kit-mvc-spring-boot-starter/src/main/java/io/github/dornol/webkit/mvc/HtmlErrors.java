package io.github.dornol.webkit.mvc;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;

/**
 * Sends browsers to the error page instead of answering with JSON, if the application wants that. The page is rendered
 * by {@link ProblemErrorController}, which passes the problem on to the template.
 */
final class HtmlErrors {

    static final String PROPERTY = "web-kit.html-errors";

    private static final String PROBLEM_ATTRIBUTE = HtmlErrors.class.getName() + ".PROBLEM";

    private final boolean enabled;

    HtmlErrors(boolean enabled) {
        this.enabled = enabled;
    }

    boolean isEnabled() {
        return enabled;
    }

    /**
     * Whether the client names HTML, and not JSON before it. Browsers do so when they open a page, but scripts usually
     * accept anything.
     */
    boolean isWantedBy(HttpServletRequest request) {
        if (!enabled) {
            return false;
        }
        List<MediaType> accepted;
        try {
            accepted = new ArrayList<>(
                    MediaType.parseMediaTypes(Collections.list(request.getHeaders(HttpHeaders.ACCEPT))));
        }
        catch (InvalidMediaTypeException ex) {
            return false;
        }
        // The sort is stable, so types of the same quality keep their order.
        accepted.sort(Comparator.comparingDouble(MediaType::getQualityValue).reversed());
        for (MediaType type : accepted) {
            if (type.equalsTypeAndSubtype(MediaType.TEXT_HTML)
                    || type.equalsTypeAndSubtype(MediaType.APPLICATION_XHTML_XML)) {
                return true;
            }
            if (type.getSubtype().equals("json") || type.getSubtype().endsWith("+json")) {
                return false;
            }
        }
        return false;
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
