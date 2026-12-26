package io.github.dornol.webkit.test.duplicate;

import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;

public enum FirstError implements ErrorCode {
    NOT_FOUND, FIRST;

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
