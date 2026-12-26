package io.github.dornol.webkit.test.typo;

import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.test.good.OrderError;
import io.github.dornol.webkit.web.openapi.ApiErrors;

class TypoController {

    @ApiErrors(type = OrderError.class, codes = {"SOLD_OUT", "SOLDOUT"})
    void order() {
    }

    interface Api {

        @ApiErrors(type = OrderError.class, codes = "PAID")
        @ApiErrors(type = ErrorCode.class)
        void pay();
    }
}
