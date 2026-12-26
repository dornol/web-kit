package io.github.dornol.webkit.web.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.web.audit.AuditRecord;
import io.github.dornol.webkit.web.audit.AuditWriter;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class AuditLogTest {

    @Test
    void failedWriterStopsNoOtherAndCannotFakeLogLines(CapturedOutput output) {
        List<AuditRecord> written = new ArrayList<>();
        AuditWriter broken = entry -> {
            throw new IllegalStateException("table is gone");
        };
        AuditWriter working = written::add;
        var beans = new StaticListableBeanFactory(Map.of("broken", broken, "working", working));
        AuditRecord entry = new AuditRecord(Instant.now(), "order.cancel", null, null, "POST", "/orders/a%0Ab",
                Map.of("id", "a\nb"), 200, null, null);

        new AuditLog(beans.getBeanProvider(AuditWriter.class)).write(entry);

        assertThat(written).containsExactly(entry);
        assertThat(output).contains("order.cancel", "id=a_b", "table is gone").doesNotContain("id=a\nb");
    }
}
