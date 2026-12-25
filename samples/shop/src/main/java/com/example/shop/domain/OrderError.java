package com.example.shop.domain;

import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.core.ErrorType;

public enum OrderError implements ErrorCode {
    PRODUCT_NOT_FOUND(ErrorType.NOT_FOUND, "There is no such product"),
    ORDER_NOT_FOUND(ErrorType.NOT_FOUND, "There is no such order"),
    NOT_YOUR_ORDER(ErrorType.PERMISSION_DENIED, "This order belongs to someone else"),
    OUT_OF_STOCK(ErrorType.CONFLICT, "Only {0} left"),
    COUPON_NOT_FOUND(ErrorType.NOT_FOUND, "There is no such coupon"),
    ALREADY_PAID(ErrorType.CONFLICT, "The order has already been paid");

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
