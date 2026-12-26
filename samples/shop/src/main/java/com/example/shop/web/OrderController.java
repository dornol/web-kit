package com.example.shop.web;

import com.example.shop.domain.Order;
import com.example.shop.domain.OrderError;
import com.example.shop.domain.OrderService;
import io.github.dornol.webkit.web.audit.Audited;
import io.github.dornol.webkit.web.guard.Idempotent;
import io.github.dornol.webkit.web.guard.RateLimit;
import io.github.dornol.webkit.web.openapi.ApiErrors;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import java.security.Principal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OrderController {

    private final OrderService orders;
    private final OrderExporter exporter;
    private final DeliveryClient deliveries;

    OrderController(OrderService orders, OrderExporter exporter, DeliveryClient deliveries) {
        this.orders = orders;
        this.exporter = exporter;
        this.deliveries = deliveries;
    }

    @ApiErrors(type = OrderError.class, codes = {"PRODUCT_NOT_FOUND", "OUT_OF_STOCK"})
    @PostMapping("/orders")
    ResponseEntity<Order> place(@Valid @RequestBody OrderRequest request, Principal user) {
        Order order = orders.place(user.getName(), request.product(), request.quantity());
        return ResponseEntity.created(URI.create("/orders/" + order.id())).body(order);
    }

    @ApiErrors(type = OrderError.class, codes = {"ORDER_NOT_FOUND", "NOT_YOUR_ORDER"})
    @GetMapping("/orders/{id}")
    Order find(@PathVariable long id, Principal user) {
        return orders.find(id, user.getName());
    }

    /** The server of the delivery company is down, which is answered with 502 and not with 500. */
    @ApiErrors(type = OrderError.class, codes = {"ORDER_NOT_FOUND", "NOT_YOUR_ORDER"})
    @GetMapping("/orders/{id}/delivery")
    DeliveryClient.Delivery delivery(@PathVariable long id, Principal user) {
        return deliveries.find(orders.find(id, user.getName()).id());
    }

    /** Sending it again with the same Idempotency-Key returns the first receipt instead of ALREADY_PAID. */
    @Idempotent
    @Audited("order.pay")
    @ApiErrors(type = OrderError.class, codes = {"ORDER_NOT_FOUND", "NOT_YOUR_ORDER", "ALREADY_PAID"})
    @PostMapping("/payments")
    Order pay(@Valid @RequestBody PaymentRequest request, Principal user) {
        return orders.pay(request.orderId(), user.getName());
    }

    /** Without a limit, somebody could try all codes. */
    @RateLimit(requests = 5, per = "1m")
    @ApiErrors(type = OrderError.class, codes = "COUPON_NOT_FOUND")
    @GetMapping("/coupons/{code}")
    Coupon coupon(@PathVariable String code) {
        return new Coupon(code, orders.discount(code));
    }

    /** Only for admins, see {@link SecurityConfiguration}. A second export at the same time gets 503. */
    @Audited("order.export")
    @GetMapping(path = "/orders/export", produces = "text/csv")
    String export() throws InterruptedException {
        return exporter.export();
    }

    record OrderRequest(@NotBlank String product, @Positive int quantity) {
    }

    record Coupon(String code, int discountPercent) {
    }

    record PaymentRequest(@Positive long orderId) {
    }
}
