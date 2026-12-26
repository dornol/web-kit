package consumer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import io.github.dornol.webkit.test.ErrorCodeAssertions;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WebConsumerTest {

    enum BookError implements ErrorCode {
        BOOK_NOT_FOUND;

        @Override
        public ErrorType type() {
            return ErrorType.NOT_FOUND;
        }

        @Override
        public String code() {
            return name();
        }

        @Override
        public String message() {
            return "Book not found";
        }
    }

    @SpringBootApplication
    @RestController
    static class App {

        @GetMapping("/books/1")
        String book() {
            throw new BusinessException(BookError.BOOK_NOT_FOUND);
        }
    }

    @Value("${local.server.port}")
    int port;

    @Test
    void errorsAreProblems() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/books/1")).build();
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(response.body()).contains("\"code\":\"BOOK_NOT_FOUND\"", "\"detail\":\"Book not found\"");
    }

    @Test
    void testModuleFindsTheCodes() {
        ErrorCodeAssertions.assertCodesAreUnique("consumer");
    }
}
