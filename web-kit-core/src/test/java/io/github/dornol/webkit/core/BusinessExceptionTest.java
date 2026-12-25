package io.github.dornol.webkit.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BusinessExceptionTest {

    private enum OrderError implements ErrorCode {
        ORDER_NOT_FOUND(ErrorType.NOT_FOUND, "주문을 찾을 수 없습니다"),
        OUT_OF_STOCK(ErrorType.CONFLICT, "재고가 {0}개 부족합니다"),
        BROKEN(ErrorType.INTERNAL, "깨진 {0 문구");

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
        @Serial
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
    void fillsArgumentsIntoMessage() {
        var exception = new BusinessException(OrderError.OUT_OF_STOCK).args(3);

        assertEquals("재고가 3개 부족합니다", exception.getMessage());
        assertEquals(List.of(3), exception.args());
        assertEquals("재고가 {0}개 부족합니다", new BusinessException(OrderError.OUT_OF_STOCK).getMessage());
        assertEquals("재고가 null개 부족합니다",
                new BusinessException(OrderError.OUT_OF_STOCK).args(new Object[] {null}).getMessage());
    }

    @Test
    void brokenPatternFallsBackToTheRawMessage() {
        assertEquals("깨진 {0 문구", new BusinessException(OrderError.BROKEN).args(1).getMessage());
    }

    @Test
    void keepsDataInOrder() {
        var exception = new BusinessException(OrderError.OUT_OF_STOCK).data("b", 1).data("a", null);

        assertEquals(List.of("b", "a"), List.copyOf(exception.data().keySet()));
        assertThrows(UnsupportedOperationException.class, () -> exception.data().put("c", 1));
        assertThrows(NullPointerException.class, () -> exception.data(null, 1));
        assertTrue(new BusinessException(OrderError.OUT_OF_STOCK).data().isEmpty());
    }

    @Test
    void survivesSerializationWithEnumErrorCode() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) {
            out.writeObject(new BusinessException(OrderError.OUT_OF_STOCK).args(3).data("available", 7));
        }

        try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            var restored = (BusinessException) in.readObject();
            assertSame(OrderError.OUT_OF_STOCK, restored.errorCode());
            assertEquals("재고가 3개 부족합니다", restored.getMessage());
            assertEquals(Map.of("available", 7), restored.data());
        }
    }
}
