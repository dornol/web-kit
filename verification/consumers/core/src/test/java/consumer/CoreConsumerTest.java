package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.dornol.webkit.core.BusinessException;
import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;
import org.junit.jupiter.api.Test;

class CoreConsumerTest {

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

    @Test
    void worksWithoutSpring() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("org.springframework.core.SpringVersion"));
        assertEquals("BOOK_NOT_FOUND", new BusinessException(BookError.BOOK_NOT_FOUND).errorCode().code());
    }
}
