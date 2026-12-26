package io.github.dornol.webkit.webflux;

import io.github.dornol.webkit.web.internal.ExceptionMapper;
import io.github.dornol.webkit.web.internal.ExceptionTranslator;
import io.github.dornol.webkit.web.internal.Problems;
import io.github.dornol.webkit.web.internal.RequestLog;
import io.github.dornol.webkit.web.internal.ValidationErrors;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.DisconnectedClientHelper;
import reactor.core.Exceptions;
import reactor.core.publisher.Mono;

/**
 * Answers every exception that nobody else has handled, from controllers and filters alike. It sits outside Spring
 * Security, which therefore still gets its own exceptions first.
 */
final class WebKitExceptionHandler implements ErrorWebExceptionHandler, Ordered {

    private static final Log logger = LogFactory.getLog(WebKitExceptionHandler.class);

    private final ExceptionTranslator translator;
    private final ValidationErrors validationErrors;
    private final MessageSource messageSource;
    private final ErrorRecorder recorder;
    private final ProblemRenderer renderer;

    WebKitExceptionHandler(ExceptionTranslator translator, ValidationErrors validationErrors,
            MessageSource messageSource, ErrorRecorder recorder, ProblemRenderer renderer) {
        this.translator = translator;
        this.validationErrors = validationErrors;
        this.messageSource = messageSource;
        this.recorder = recorder;
        this.renderer = renderer;
    }

    /** The order of the handler of Spring Boot, which this one replaces. */
    @Override
    public int getOrder() {
        return -1;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable thrown) {
        // Reactor wraps checked exceptions.
        Throwable ex = Exceptions.unwrap(thrown);
        Result result = Exchanges.withLocale(exchange, () -> translate(ex));
        HttpStatusCode status = result.status();
        RequestLog.withTraceId(Exchanges.traceId(exchange),
                () -> ExceptionTranslator.log(logger, ex, result.problem(), status, result.logStackTrace()));
        recorder.record(exchange, status.value(), Problems.code(result.problem(), status), ex);

        if (exchange.getResponse().isCommitted()) {
            return Mono.error(thrown);
        }
        if (DisconnectedClientHelper.isClientDisconnectedException(ex)) {
            exchange.getResponse().setStatusCode(status);
            return exchange.getResponse().setComplete();
        }
        return renderer.render(exchange, result.problem(), status, result.headers(), ex);
    }

    private Result translate(Throwable ex) {
        if (ex instanceof ErrorResponse response) {
            ProblemDetail body = body(ex, response);
            translator.hideDetail(body, response.getStatusCode());
            return new Result(body, response.getStatusCode(), response.getHeaders(), false);
        }
        if (ex instanceof Exception exception) {
            ExceptionMapper.Mapping mapping = translator.translate(exception);
            return new Result(mapping.body(), HttpStatusCode.valueOf(mapping.body().getStatus()), new HttpHeaders(),
                    mapping.logStackTrace());
        }
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        ProblemDetail body = ProblemDetail.forStatus(status);
        translator.hideDetail(body, status);
        return new Result(body, status, new HttpHeaders(), false);
    }

    private ProblemDetail body(Throwable ex, ErrorResponse response) {
        if (ex instanceof WebExchangeBindException bindException) {
            return validationErrors.problem(bindException.getBindingResult(), messageSource);
        }
        // A wrong return value is a server bug; Spring reports it as 500.
        if (ex instanceof HandlerMethodValidationException validation && !validation.isForReturnValue()) {
            return validationErrors.problem(validation, messageSource);
        }
        SpringDetails.align(response);
        return response.updateAndGetBody(messageSource, LocaleContextHolder.getLocale());
    }

    private record Result(ProblemDetail problem, HttpStatusCode status, HttpHeaders headers, boolean logStackTrace) {
    }
}
