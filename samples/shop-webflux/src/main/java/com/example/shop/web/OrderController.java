package com.example.shop.web;

import com.example.shop.domain.Order;
import com.example.shop.domain.OrderError;
import com.example.shop.domain.OrderService;
import io.github.dornol.webkit.web.audit.Audited;
import io.github.dornol.webkit.web.guard.Idempotent;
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
import reactor.core.publisher.Mono;

@RestController
class OrderController {

    private final OrderService orders;
    private final DeliveryClient deliveries;

    OrderController(OrderService orders, DeliveryClient deliveries) {
        this.orders = orders;
        this.deliveries = deliveries;
    }

    @ApiErrors(type = OrderError.class, codes = {"PRODUCT_NOT_FOUND", "OUT_OF_STOCK"})
    @PostMapping("/orders")
    Mono<ResponseEntity<Order>> place(@Valid @RequestBody Mono<OrderRequest> body, Principal user) {
        return body.map(request -> orders.place(user.getName(), request.product(), request.quantity()))
                .map(order -> ResponseEntity.created(URI.create("/orders/" + order.id())).body(order));
    }

    @ApiErrors(type = OrderError.class, codes = {"ORDER_NOT_FOUND", "NOT_YOUR_ORDER"})
    @GetMapping("/orders/{id}")
    Mono<Order> find(@PathVariable long id, Principal user) {
        return Mono.fromCallable(() -> orders.find(id, user.getName()));
    }

    /** The server of the delivery company is down, which is answered with 502 and not with 500. */
    @ApiErrors(type = OrderError.class, codes = {"ORDER_NOT_FOUND", "NOT_YOUR_ORDER"})
    @GetMapping("/orders/{id}/delivery")
    Mono<DeliveryClient.Delivery> delivery(@PathVariable long id, Principal user) {
        return find(id, user).flatMap(order -> deliveries.find(order.id()));
    }

    /** The payment is finished and its receipt kept even if the client goes away in between. */
    @Idempotent
    @Audited("order.pay")
    @ApiErrors(type = OrderError.class, codes = {"ORDER_NOT_FOUND", "NOT_YOUR_ORDER", "ALREADY_PAID"})
    @PostMapping("/payments")
    Mono<Order> pay(@Valid @RequestBody Mono<PaymentRequest> body, Principal user) {
        return body.map(request -> orders.pay(request.orderId(), user.getName()));
    }

    record OrderRequest(@NotBlank String product, @Positive int quantity) {
    }

    record PaymentRequest(@Positive long orderId) {
    }
}
