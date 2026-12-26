package io.github.dornol.webkit.test.good;

import io.github.dornol.webkit.web.openapi.ApiErrors;

public interface OrderApi {

    @ApiErrors(type = OrderError.class, codes = "SOLD_OUT")
    @ApiErrors(type = CouponError.class)
    void order();
}
