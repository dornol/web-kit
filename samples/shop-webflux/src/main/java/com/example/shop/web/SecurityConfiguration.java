package com.example.shop.web;

import io.github.dornol.webkit.webflux.ProblemAuthenticationEntryPoint;
import io.github.dornol.webkit.webflux.ProblemResponseWriter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.MapReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.HttpBasicServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    SecurityWebFilterChain chain(ServerHttpSecurity http, ProblemAuthenticationEntryPoint entryPoint,
            ServerAccessDeniedHandler deniedHandler) {
        return http
                .authorizeExchange(exchanges -> exchanges
                        // Closed by web-kit unless the profile "local" opens them.
                        .pathMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html", "/webjars/**").permitAll()
                        // The frontend has no secrets. Its data comes from the API, which needs a login.
                        .pathMatchers("/", "/index.html", "/app.js", "/pages/**").permitAll()
                        .pathMatchers("/actuator/**").hasRole("ADMIN")
                        .anyExchange().authenticated())
                .httpBasic(basic -> basic.authenticationEntryPoint(entryPoint))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                // For clients that send their credentials themselves. Keep it on for browser sessions.
                .csrf(csrf -> csrf.disable())
                .build();
    }

    /** Adds the header that makes browsers ask for the password. */
    @Bean
    ProblemAuthenticationEntryPoint entryPoint(ProblemResponseWriter writer) {
        var basic = new HttpBasicServerAuthenticationEntryPoint();
        basic.setRealm("shop");
        return new ProblemAuthenticationEntryPoint(writer, basic);
    }

    /** Only for the sample. The server listens on localhost only. */
    @Bean
    MapReactiveUserDetailsService users() {
        return new MapReactiveUserDetailsService(
                User.withUsername("kim").password("{noop}pw").roles("USER").build(),
                User.withUsername("lee").password("{noop}pw").roles("USER").build(),
                User.withUsername("admin").password("{noop}pw").roles("ADMIN").build());
    }
}
