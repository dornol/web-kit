package com.example.shop.web;

import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import io.github.dornol.webkit.web.task.TaskErrorReport;
import io.github.dornol.webkit.web.task.TaskErrorReporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stands for a message to Slack or a similar service. Send real ones asynchronously.
 *
 * <p>{@code web-kit.error-reports.interval} keeps it from being called for every request while something is down.
 */
@Component
class AlertingErrorReporter implements ErrorReporter, TaskErrorReporter {

    private static final Logger log = LoggerFactory.getLogger(AlertingErrorReporter.class);

    @Override
    public void report(ErrorReport report) {
        log.info("ALERT {} {} failed with {}, {} times, traceId={}",
                report.method(), report.path(), report.code(), report.count(), report.traceId());
    }

    @Override
    public void report(TaskErrorReport report) {
        log.info("ALERT {} failed with {}, {} times",
                report.task(), report.exception().toString(), report.count());
    }
}
