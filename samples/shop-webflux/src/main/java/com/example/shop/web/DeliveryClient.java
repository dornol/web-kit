package com.example.shop.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/** Calls the server of a delivery company. Nothing listens at the default address, so every call fails. */
@Component
class DeliveryClient {

    private final WebClient client;

    /** Only clients from the builder of Spring Boot are logged. */
    DeliveryClient(WebClient.Builder builder, @Value("${shop.delivery-url}") String url) {
        this.client = builder.baseUrl(url).build();
    }

    /** Needs no onErrorResume: web-kit answers with 502 or 504 if the other server fails. */
    Mono<Delivery> find(long orderId) {
        return client.get().uri("/deliveries/{orderId}", orderId).retrieve().bodyToMono(Delivery.class);
    }

    record Delivery(long orderId, String status) {
    }
}
