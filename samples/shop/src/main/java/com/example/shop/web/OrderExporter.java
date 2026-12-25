package com.example.shop.web;

import com.example.shop.domain.OrderService;
import java.time.Duration;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.resilience.annotation.ConcurrencyLimit.ThrottlePolicy;
import org.springframework.stereotype.Component;

@Component
class OrderExporter {

    private final OrderService orders;
    private final Duration duration;

    OrderExporter(OrderService orders, @Value("${shop.export-duration}") Duration duration) {
        this.orders = orders;
        this.duration = duration;
    }

    /** The limit is per server. */
    @ConcurrencyLimit(limit = 1, policy = ThrottlePolicy.REJECT)
    public String export() throws InterruptedException {
        // Stands for the time a large file takes.
        Thread.sleep(duration.toMillis());
        return orders.all().stream()
                .map(order -> order.id() + "," + order.product() + "," + order.quantity() + "," + order.paid())
                .collect(Collectors.joining("\n", "id,product,quantity,paid\n", "\n"));
    }
}
