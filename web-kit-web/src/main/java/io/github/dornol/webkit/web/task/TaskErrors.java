package io.github.dornol.webkit.web.task;

import io.github.dornol.webkit.web.internal.AlertThrottle;
import java.lang.reflect.UndeclaredThrowableException;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;

/** Passes errors on to the reporters of the application. */
final class TaskErrors implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(TaskErrors.class);

    private final ObjectProvider<TaskErrorReporter> reporters;
    private final AlertThrottle<TaskErrorReport> throttle;

    /** The reporters are looked up when needed, so that they may depend on anything. */
    TaskErrors(ObjectProvider<TaskErrorReporter> reporters, Duration alertInterval) {
        this.reporters = reporters;
        this.throttle = new AlertThrottle<>(alertInterval, this::send);
    }

    void report(String task, Throwable exception) {
        // Spring wraps checked exceptions of scheduled methods.
        Throwable cause = exception instanceof UndeclaredThrowableException && exception.getCause() != null
                ? exception.getCause() : exception;
        throttle.add(task + " " + AlertThrottle.origin(cause), new TaskErrorReport(task, cause, MDC.get("traceId")));
    }

    @Override
    public void close() {
        throttle.close();
    }

    private void send(TaskErrorReport last, int count) {
        TaskErrorReport report = count == 1
                ? last : new TaskErrorReport(last.task(), last.exception(), last.traceId(), count);
        reporters.orderedStream().forEach(reporter -> report(reporter, report));
    }

    private static void report(TaskErrorReporter reporter, TaskErrorReport report) {
        try {
            reporter.report(report);
        }
        catch (RuntimeException ex) {
            log.warn("TaskErrorReporter {} failed", reporter.getClass().getName(), ex);
        }
    }
}
