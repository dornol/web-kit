package io.github.dornol.webkit.mvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** An advice of the application wins even without {@code @Order}. */
@SpringBootTest
@AutoConfigureMockMvc
class ApplicationAdvicePriorityTest {

    @Autowired
    MockMvc mvc;

    @Test
    void applicationAdviceWins() throws Exception {
        mvc.perform(get("/business")).andExpect(status().isAccepted()).andExpect(content().string("app business"));
        mvc.perform(get("/denied")).andExpect(status().isAccepted()).andExpect(content().string("app denied"));
    }

    @Test
    void exceptionsTheApplicationDoesNotHandleStillUseWebKit() throws Exception {
        mvc.perform(get("/unknown")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    enum AppError implements ErrorCode {
        SAMPLE;

        @Override
        public ErrorType type() {
            return ErrorType.CONFLICT;
        }

        @Override
        public String code() {
            return name();
        }

        @Override
        public String message() {
            return "sample";
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({AppAdvice.class, TestController.class})
    static class App {
        @Bean
        SecurityFilterChain chain(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll()).build();
        }
    }

    @RestControllerAdvice
    static class AppAdvice {
        @ExceptionHandler
        @ResponseStatus(HttpStatus.ACCEPTED)
        String business(BusinessException ex) {
            return "app business";
        }

        @ExceptionHandler
        @ResponseStatus(HttpStatus.ACCEPTED)
        String denied(AccessDeniedException ex) {
            return "app denied";
        }
    }

    @RestController
    static class TestController {
        @GetMapping("/business")
        void business() {
            throw new BusinessException(AppError.SAMPLE);
        }

        @GetMapping("/denied")
        void denied() {
            throw new AccessDeniedException("denied");
        }

        @GetMapping("/unknown")
        void unknown() {
            throw new IllegalStateException();
        }
    }
}
