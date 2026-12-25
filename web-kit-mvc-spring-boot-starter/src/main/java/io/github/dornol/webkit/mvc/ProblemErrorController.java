package io.github.dornol.webkit.mvc;

import io.github.dornol.webkit.core.BusinessException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.web.ErrorProperties;
import org.springframework.boot.webmvc.autoconfigure.error.BasicErrorController;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorViewResolver;
import org.springframework.boot.webmvc.error.ErrorAttributes;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.servlet.ModelAndView;

/**
 * Answers errors that never reached Spring MVC, such as exceptions in servlet filters and {@code sendError} calls.
 * Browsers that ask for HTML still get the error page of Spring Boot.
 */
class ProblemErrorController extends BasicErrorController {

    private final ErrorAttributes errorAttributes;
    private final WebKitMessages messages;
    private final ErrorRecorder recorder;

    ProblemErrorController(ErrorAttributes errorAttributes, ErrorProperties errorProperties,
            List<ErrorViewResolver> errorViewResolvers, WebKitMessages messages, ErrorRecorder recorder) {
        super(errorAttributes, errorProperties, errorViewResolvers);
        this.errorAttributes = errorAttributes;
        this.messages = messages;
        this.recorder = recorder;
    }

    @Override
    public ModelAndView errorHtml(HttpServletRequest request, HttpServletResponse response) {
        HttpStatus status = getStatus(request);
        recorder.record(request, status.value(), ProblemCodes.of(status), exception(request));
        return super.errorHtml(request, response);
    }

    @Override
    public ResponseEntity<Map<String, @Nullable Object>> error(HttpServletRequest request) {
        HttpStatus status = getStatus(request);
        if (!status.isError()) {
            return super.error(request);
        }
        Throwable exception = exception(request);
        ProblemDetail problem;
        if (exception instanceof BusinessException ex) {
            // The container only knows 500 for exceptions, but the error code says more.
            problem = Problems.of(ex, messages);
        }
        else {
            problem = ProblemDetail.forStatus(status);
            problem.setDetail(Problems.fixedDetail(status, messages));
        }
        HttpStatus responseStatus = HttpStatus.valueOf(problem.getStatus());
        Problems.complete(problem, responseStatus, request);
        recorder.record(request, responseStatus.value(), Problems.code(problem, responseStatus), exception);
        return ResponseEntity.status(responseStatus)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(toMap(problem));
    }

    private @Nullable Throwable exception(HttpServletRequest request) {
        Throwable error = errorAttributes.getError(new ServletWebRequest(request));
        while (error instanceof ServletException && error.getCause() != null) {
            error = error.getCause();
        }
        return error;
    }

    /** The overridden method has to return a map. */
    private static Map<String, @Nullable Object> toMap(ProblemDetail problem) {
        Map<String, @Nullable Object> body = new LinkedHashMap<>();
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        if (problem.getDetail() != null) {
            body.put("detail", problem.getDetail());
        }
        if (problem.getInstance() != null) {
            body.put("instance", problem.getInstance().toString());
        }
        if (problem.getProperties() != null) {
            body.putAll(problem.getProperties());
        }
        return body;
    }
}
