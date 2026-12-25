package com.example.shop.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Calls the server of a delivery company. Nothing listens at the default address, so every call fails. */
@Component
class DeliveryClient {

    private final RestClient client;

    /** Only clients from the builder of Spring Boot are logged. */
    DeliveryClient(RestClient.Builder builder, @Value("${shop.delivery-url}") String url) {
        this.client = builder.baseUrl(url).build();
    }

    /** Needs no try-catch: web-kit answers with 502 or 504 if the other server fails. */
    Delivery find(long orderId) {
        return client.get().uri("/deliveries/{orderId}", orderId).retrieve().body(Delivery.class);
    }

    /** Nobody waits for the result, so only the TaskErrorReporter tells about a failure. */
    @Scheduled(fixedDelayString = "${shop.delivery-check-interval}",
            initialDelayString = "${shop.delivery-check-interval}")
    void check() {
        client.get().uri("/health").retrieve().toBodilessEntity();
    }

    record Delivery(long orderId, String status) {
    }
}
