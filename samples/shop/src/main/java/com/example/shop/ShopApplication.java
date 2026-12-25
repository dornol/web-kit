package com.example.shop;

import com.example.shop.domain.OrderService;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.scheduling.annotation.EnableScheduling;

/** {@code @EnableResilientMethods} turns on {@code @ConcurrencyLimit}, which Spring Boot does not do itself. */
@SpringBootApplication
@EnableResilientMethods
@EnableScheduling
public class ShopApplication {

    public static void main(String[] args) {
        SpringApplication.run(ShopApplication.class, args);
    }

    /** The domain does not know Spring, so it is connected here. */
    @Bean
    OrderService orderService() {
        return new OrderService();
    }
}
