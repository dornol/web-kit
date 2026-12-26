package com.example.shop;

import static io.github.dornol.webkit.test.ErrorCodeAssertions.assertApiErrorsExist;
import static io.github.dornol.webkit.test.ErrorCodeAssertions.assertCodesAreUnique;

import org.junit.jupiter.api.Test;

/** Mistakes with error codes that the compiler does not see. */
class ErrorCodesTest {

    @Test
    void codesAreUnique() {
        assertCodesAreUnique("com.example.shop");
    }

    @Test
    void apiErrorsHaveNoTypos() {
        assertApiErrorsExist("com.example.shop");
    }
}
