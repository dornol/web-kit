package io.github.dornol.webkit.mvc.task;

import java.lang.reflect.UndeclaredThrowableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;

/** Passes errors on to the reporters of the application. */
final class TaskErrors {

    private static final Logger log = LoggerFactory.getLogger(TaskErrors.class);

    private final ObjectProvider<TaskErrorReporter> reporters;

    /** The reporters are looked up when needed, so that they may depend on anything. */
    TaskErrors(ObjectProvider<TaskErrorReporter> reporters) {
        this.reporters = reporters;
    }

    void report(String task, Throwable exception) {
        // Spring wraps checked exceptions of scheduled methods.
        Throwable cause = exception instanceof UndeclaredThrowableException && exception.getCause() != null
                ? exception.getCause() : exception;
        TaskErrorReport report = new TaskErrorReport(task, cause, MDC.get("traceId"));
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
