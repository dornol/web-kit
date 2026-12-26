package io.github.dornol.webkit.test.duplicate;

import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;

public enum SecondError implements ErrorCode {
    SECOND, NOT_FOUND;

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
