package com.example.shop.web;

import io.github.dornol.webkit.web.audit.AuditRecord;
import io.github.dornol.webkit.web.audit.AuditWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Stands for a table that nobody can change afterwards. */
@Component
class LoggingAuditWriter implements AuditWriter {

    private static final Logger log = LoggerFactory.getLogger(LoggingAuditWriter.class);

    @Override
    public void write(AuditRecord entry) {
        log.info("AUDIT {} by {} from {}: {} {}, code={}", entry.action(), entry.user(), entry.address(),
                entry.path(), entry.status(), entry.code());
    }
}
