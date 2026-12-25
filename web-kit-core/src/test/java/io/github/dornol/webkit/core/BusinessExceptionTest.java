package io.github.dornol.webkit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.Test;

class BusinessExceptionTest {

    private enum OrderError implements ErrorCode {
        ORDER_NOT_FOUND(ErrorType.NOT_FOUND, "주문을 찾을 수 없습니다");

        private final ErrorType type;
        private final String message;

        OrderError(ErrorType type, String message) {
            this.type = type;
            this.message = message;
        }

        @Override
        public ErrorType type() {
            return type;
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

    private static class OrderNotFoundException extends BusinessException {
        private static final long serialVersionUID = 1L;

        OrderNotFoundException() {
            super(OrderError.ORDER_NOT_FOUND);
        }
    }

    @Test
    void carriesErrorCodeAndItsMessage() {
        var exception = new BusinessException(OrderError.ORDER_NOT_FOUND);

        assertSame(OrderError.ORDER_NOT_FOUND, exception.errorCode());
        assertEquals("주문을 찾을 수 없습니다", exception.getMessage());
        assertNull(exception.getCause());
    }

    @Test
    void keepsCauseWithoutChangingMessage() {
        var cause = new IllegalStateException("internal detail");

        var exception = new BusinessException(OrderError.ORDER_NOT_FOUND, cause);

        assertSame(OrderError.ORDER_NOT_FOUND, exception.errorCode());
        assertSame(cause, exception.getCause());
        assertEquals("주문을 찾을 수 없습니다", exception.getMessage());
    }

    @Test
    void rejectsNullErrorCode() {
        var withoutCause = assertThrows(NullPointerException.class, () -> new BusinessException(null));
        var withCause = assertThrows(NullPointerException.class,
                () -> new BusinessException(null, new IllegalStateException()));

        assertEquals("errorCode", withoutCause.getMessage());
        assertEquals("errorCode", withCause.getMessage());
    }

    @Test
    void canBeExtended() {
        BusinessException exception = assertThrows(BusinessException.class, () -> {
            throw new OrderNotFoundException();
        });

        assertSame(OrderError.ORDER_NOT_FOUND, exception.errorCode());
    }

    @Test
    void survivesSerializationWithEnumErrorCode() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) {
            out.writeObject(new BusinessException(OrderError.ORDER_NOT_FOUND));
        }

        try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            var restored = (BusinessException) in.readObject();
            assertSame(OrderError.ORDER_NOT_FOUND, restored.errorCode());
            assertEquals("주문을 찾을 수 없습니다", restored.getMessage());
        }
    }
}
