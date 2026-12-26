package io.github.dornol.webkit.test.good;

import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;

public enum OrderError implements ErrorCode {
    SOLD_OUT, ALREADY_PAID;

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
