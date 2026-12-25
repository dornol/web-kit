package io.github.dornol.webkit.mvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import java.util.Locale;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

class LocalizedMessagesTest {

    private static void expectDetail(MockMvc mvc, String path, String language, String detail) throws Exception {
        mvc.perform(get(path).header("Accept-Language", language).locale(Locale.forLanguageTag(language)))
                .andExpect(jsonPath("$.detail").value(detail));
    }

    @Nested
    @SpringBootTest(classes = App.class)
    @AutoConfigureMockMvc
    class WithoutApplicationMessages {

        @Autowired
        MockMvc mvc;

        @ParameterizedTest
        @CsvSource({"/unknown, ko-KR, 서버에서 오류가 발생했습니다", "/unknown, en, An error occurred on the server",
                "/unknown, fr, An error occurred on the server", "/form?size=x, ko, 요청 값이 올바르지 않습니다",
                "/balance, en, 잔액이 부족합니다", "/stock, en, '재고가 1,000개 부족합니다 (A-100)'",
                "/broken, en, '깨진 {0 문구'", "/gone, en, reason.gone"})
        void usesBuiltInTexts(String path, String language, String detail) throws Exception {
            expectDetail(mvc, path, language, detail);
        }

        @ParameterizedTest
        @CsvSource({"ko, 형식이 올바르지 않습니다", "en, The format is not valid"})
        void translatesTypeMismatch(String language, String message) throws Exception {
            mvc.perform(get("/form?size=x").locale(Locale.forLanguageTag(language)))
                    .andExpect(jsonPath("$.errors[0].message").value(message));
        }
    }

    @Nested
    @SpringBootTest(classes = App.class, properties = {"spring.messages.basename=app-messages/messages",
            "spring.messages.fallback-to-system-locale=false"})
    @AutoConfigureMockMvc
    class WithApplicationMessages {

        @Autowired
        MockMvc mvc;

        @ParameterizedTest
        @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
                "/balance | en | You don't have enough balance", "/unknown | en | Something went wrong",
                "/gone | en | Deleted", "/stock | en | Short by 1,000 item(s) of A-100",
                "/stock | de | 재고 1.000개 부족 (앱)", "/broken | en | 깨진 {0 문구"})
        void applicationMessagesWin(String path, String language, String detail) throws Exception {
            expectDetail(mvc, path, language, detail);
        }
    }

    @Nested
    @SpringBootTest(classes = App.class, properties = {"spring.messages.basename=app-messages/messages",
            "spring.messages.fallback-to-system-locale=false", "spring.messages.use-code-as-default-message=true"})
    @AutoConfigureMockMvc
    class WithCodeAsDefaultMessage {

        @Autowired
        MockMvc mvc;

        @ParameterizedTest
        @CsvSource({"/balance, ko, 잔액이 부족합니다 (앱)", "/unknown, ko, 서버에서 오류가 발생했습니다"})
        void neverAnswersWithMessageKey(String path, String language, String detail) throws Exception {
            expectDetail(mvc, path, language, detail);
        }
    }

    enum AccountError implements ErrorCode {
        INSUFFICIENT_BALANCE("잔액이 부족합니다"),
        OUT_OF_STOCK("재고가 {0}개 부족합니다 ({1})"),
        BROKEN("깨진 {0 문구");

        private final String message;

        AccountError(String message) {
            this.message = message;
        }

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
            return message;
        }
    }

    record Form(int size) {
    }

    @ResponseStatus(code = HttpStatus.GONE, reason = "reason.gone")
    static class GoneException extends RuntimeException {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class App {
    }

    @RestController
    static class TestController {

        @GetMapping("/unknown")
        void unknown() {
            throw new IllegalStateException();
        }

        @GetMapping("/balance")
        void balance() {
            throw new BusinessException(AccountError.INSUFFICIENT_BALANCE);
        }

        @GetMapping("/stock")
        void stock() {
            throw new BusinessException(AccountError.OUT_OF_STOCK).args(1000, "A-100");
        }

        @GetMapping("/broken")
        void broken() {
            throw new BusinessException(AccountError.BROKEN).args(1);
        }

        @GetMapping("/gone")
        void gone() {
            throw new GoneException();
        }

        @GetMapping("/form")
        void form(Form form) {
        }
    }
}
