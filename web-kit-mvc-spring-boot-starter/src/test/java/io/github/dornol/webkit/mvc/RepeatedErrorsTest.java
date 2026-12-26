package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.dornol.webkit.web.ErrorReport;
import io.github.dornol.webkit.web.ErrorReporter;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(properties = "web-kit.error-reports.interval=2s")
@AutoConfigureMockMvc
class RepeatedErrorsTest {

    static final List<ErrorReport> REPORTS = new CopyOnWriteArrayList<>();

    @Test
    void sameErrorIsReportedOnceAndThenWithItsCount(@Autowired MockMvc mvc) throws Exception {
        for (int i = 1; i <= 5; i++) {
            mvc.perform(get("/orders/" + i)).andExpect(status().is(500));
            mvc.perform(get("/payments/" + i)).andExpect(status().is(500));
        }
        mvc.perform(get("/other")).andExpect(status().is(500));

        // Both paths fail at the same place.
        assertThat(REPORTS).extracting(ErrorReport::path).containsExactly("/orders/1", "/other");
        assertThat(REPORTS).extracting(ErrorReport::count).containsOnly(1);

        await().atMost(Duration.ofSeconds(10)).until(() -> REPORTS.size() == 3);
        ErrorReport repeated = REPORTS.get(2);
        assertThat(repeated.path()).isEqualTo("/payments/5");
        assertThat(repeated.count()).isEqualTo(9);
        assertThat(repeated.code()).isEqualTo("INTERNAL_ERROR");
        assertThat(repeated.exception()).hasMessage("wrapped 5");
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {

        @Bean
        ErrorReporter reporter() {
            return REPORTS::add;
        }
    }

    @RestController
    static class TestController {

        @GetMapping({"/orders/{id}", "/payments/{id}"})
        void fail(@PathVariable int id) {
            try {
                throw new IllegalStateException("database is down, connection " + id);
            }
            catch (IllegalStateException ex) {
                throw new IllegalArgumentException("wrapped " + id, ex);
            }
        }

        @GetMapping("/other")
        void other() {
            throw new IllegalStateException();
        }
    }
}
