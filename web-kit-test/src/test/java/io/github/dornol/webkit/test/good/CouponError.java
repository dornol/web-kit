package io.github.dornol.webkit.test.good;

import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;

public enum CouponError implements ErrorCode {
    COUPON_EXPIRED;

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
        return "message";
    }
}
