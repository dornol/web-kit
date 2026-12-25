package com.example.shop.domain;

public record Order(long id, String customer, String product, int quantity, boolean paid) {

    Order markPaid() {
        return new Order(id, customer, product, quantity, true);
    }
}
