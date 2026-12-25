package com.example.shop.domain;

import io.github.dornol.webkit.core.BusinessException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Only needs web-kit-core. Everything is in memory and starts fresh with the application. */
public class OrderService {

    private final Map<String, Integer> stock = new HashMap<>(Map.of("book", 10, "pen", 1000));
    private final Map<Long, Order> orders = new TreeMap<>();

    public synchronized Order place(String customer, String product, int quantity) {
        Integer available = stock.get(product);
        if (available == null) {
            throw new BusinessException(OrderError.PRODUCT_NOT_FOUND);
        }
        if (available < quantity) {
            // The argument is for the text, the data is for the client.
            throw new BusinessException(OrderError.OUT_OF_STOCK).args(available).data("available", available);
        }
        stock.put(product, available - quantity);
        Order order = new Order(orders.size() + 1L, customer, product, quantity, false);
        orders.put(order.id(), order);
        return order;
    }

    public synchronized Order find(long id, String customer) {
        Order order = orders.get(id);
        if (order == null) {
            throw new BusinessException(OrderError.ORDER_NOT_FOUND);
        }
        if (!order.customer().equals(customer)) {
            throw new BusinessException(OrderError.NOT_YOUR_ORDER);
        }
        return order;
    }

    public synchronized Order pay(long id, String customer) {
        Order order = find(id, customer);
        if (order.paid()) {
            throw new BusinessException(OrderError.ALREADY_PAID);
        }
        Order paid = order.markPaid();
        orders.put(id, paid);
        return paid;
    }

    /** Returns the discount in percent. */
    public int discount(String coupon) {
        if (!coupon.equals("WELCOME10")) {
            throw new BusinessException(OrderError.COUPON_NOT_FOUND);
        }
        return 10;
    }

    public synchronized List<Order> of(String customer) {
        return orders.values().stream().filter(order -> order.customer().equals(customer)).toList();
    }

    public synchronized List<Order> all() {
        return new ArrayList<>(orders.values());
    }
}
