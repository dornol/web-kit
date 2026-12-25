package com.example.shop.web;

import io.github.dornol.webkit.mvc.ErrorReport;
import io.github.dornol.webkit.mvc.ErrorReporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Stands for a message to Slack or a similar service. Send real ones asynchronously. */
@Component
class AlertingErrorReporter implements ErrorReporter {

    private static final Logger log = LoggerFactory.getLogger(AlertingErrorReporter.class);

    @Override
    public void report(ErrorReport report) {
        log.info("ALERT {} {} failed with {}, traceId={}",
                report.method(), report.path(), report.code(), report.traceId());
    }
}
