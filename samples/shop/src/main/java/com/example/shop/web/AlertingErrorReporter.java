package com.example.shop.web;

import io.github.dornol.webkit.mvc.ErrorReport;
import io.github.dornol.webkit.mvc.ErrorReporter;
import io.github.dornol.webkit.mvc.task.TaskErrorReport;
import io.github.dornol.webkit.mvc.task.TaskErrorReporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Stands for a message to Slack or a similar service. Send real ones asynchronously. */
@Component
class AlertingErrorReporter implements ErrorReporter, TaskErrorReporter {

    private static final Logger log = LoggerFactory.getLogger(AlertingErrorReporter.class);

    @Override
    public void report(ErrorReport report) {
        log.info("ALERT {} {} failed with {}, traceId={}",
                report.method(), report.path(), report.code(), report.traceId());
    }

    @Override
    public void report(TaskErrorReport report) {
        log.info("ALERT {} failed with {}", report.task(), report.exception().toString());
    }
}
