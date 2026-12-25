package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The limit itself is a feature of Spring. */
@SpringBootTest
@AutoConfigureMockMvc
class ConcurrencyLimitTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    List<ErrorReport> reports;

    private MockHttpServletResponse export() {
        try {
            return mvc.perform(get("/export").header("Accept-Language", "en")).andReturn().getResponse();
        }
        catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Test
    void rejectedCallIsServiceUnavailable() throws Exception {
        var first = CompletableFuture.supplyAsync(this::export);
        MockHttpServletResponse second;
        try {
            assertThat(ExportService.ENTERED.await(5, TimeUnit.SECONDS)).isTrue();
            second = export();
        }
        finally {
            ExportService.PROCEED.countDown();
        }

        assertThat(second.getStatus()).isEqualTo(503);
        assertThat(second.getContentAsString())
                .contains("\"code\":\"SERVICE_UNAVAILABLE\"", "\"detail\":\"An error occurred on the server\"")
                .doesNotContain("ExportService");
        assertThat(reports).extracting(ErrorReport::code).containsExactly("SERVICE_UNAVAILABLE");
        assertThat(first.get(5, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
        assertThat(export().getStatus()).isEqualTo(200);
    }

    static class ExportService {

        static final CountDownLatch ENTERED = new CountDownLatch(1);
        static final CountDownLatch PROCEED = new CountDownLatch(1);

        @ConcurrencyLimit(limit = 1, policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
        public String export() {
            ENTERED.countDown();
            try {
                PROCEED.await(10, TimeUnit.SECONDS);
            }
            catch (InterruptedException ex) {
                throw new IllegalStateException(ex);
            }
            return "ok";
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableResilientMethods
    @Import({ExportController.class, ExportService.class})
    static class App {

        @Bean
        List<ErrorReport> reports() {
            return new CopyOnWriteArrayList<>();
        }

        @Bean
        ErrorReporter reporter(List<ErrorReport> reports) {
            return reports::add;
        }
    }

    @RestController
    static class ExportController {

        private final ExportService service;

        ExportController(ExportService service) {
            this.service = service;
        }

        @GetMapping("/export")
        String export() {
            return service.export();
        }
    }
}
