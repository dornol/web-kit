package io.github.dornol.webkit.test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ErrorCodeAssertionsTest {

    private static final String PACKAGE = "io.github.dornol.webkit.test.";

    @Test
    void acceptsCorrectCodes() {
        assertThatCode(() -> ErrorCodeAssertions.assertCodesAreUnique(PACKAGE + "good")).doesNotThrowAnyException();
        assertThatCode(() -> ErrorCodeAssertions.assertApiErrorsExist(PACKAGE + "good")).doesNotThrowAnyException();
    }

    @Test
    void namesBothErrorsWithTheSameCode() {
        assertThatThrownBy(() -> ErrorCodeAssertions.assertCodesAreUnique(PACKAGE + "good", PACKAGE + "duplicate"))
                .isInstanceOf(AssertionError.class).hasMessage("Several errors have the same code:\n  NOT_FOUND in "
                        + PACKAGE + "duplicate.FirstError.NOT_FOUND, " + PACKAGE + "duplicate.SecondError.NOT_FOUND");
    }

    @Test
    void overlappingPackagesAreNoDuplicates() {
        assertThatCode(() -> ErrorCodeAssertions.assertCodesAreUnique(PACKAGE + "good", PACKAGE + "good"))
                .doesNotThrowAnyException();
    }

    @Test
    void namesAllWrongCodesInApiErrors() {
        assertThatThrownBy(() -> ErrorCodeAssertions.assertApiErrorsExist(PACKAGE + "typo"))
                .isInstanceOf(AssertionError.class).hasMessageContainingAll(
                        "TypoController.order: " + PACKAGE + "good.OrderError does not have SOLDOUT",
                        "TypoController$Api.pay: " + PACKAGE + "good.OrderError does not have PAID",
                        "ErrorCode is not an enum")
                .message().doesNotContain("not have SOLD_OUT");
    }

    @Test
    void wrongPackageIsNoSuccess() {
        assertThatThrownBy(() -> ErrorCodeAssertions.assertCodesAreUnique("com.nowhere"))
                .isInstanceOf(AssertionError.class).hasMessageContaining("[com.nowhere]");
        assertThatThrownBy(() -> ErrorCodeAssertions.assertApiErrorsExist("com.nowhere"))
                .isInstanceOf(AssertionError.class).hasMessageContaining("[com.nowhere]");
    }
}
