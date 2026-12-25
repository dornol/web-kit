package com.example.shop.web;

import io.github.dornol.webkit.mvc.ProblemAuthenticationEntryPoint;
import io.github.dornol.webkit.mvc.ProblemResponseWriter;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    SecurityFilterChain chain(HttpSecurity http, ProblemAuthenticationEntryPoint entryPoint,
            AccessDeniedHandler deniedHandler) throws Exception {
        return http
                .authorizeHttpRequests(requests -> requests
                        // Otherwise an exception in a filter is answered with 401.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        // Closed by web-kit unless the profile "local" opens them.
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/orders/export", "/actuator/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .httpBasic(basic -> basic.authenticationEntryPoint(entryPoint))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // For clients that send their credentials themselves. Keep it on for browser sessions.
                .csrf(csrf -> csrf.disable())
                .build();
    }

    /** Adds the header that makes browsers ask for the password. */
    @Bean
    ProblemAuthenticationEntryPoint entryPoint(ProblemResponseWriter writer) {
        var basic = new BasicAuthenticationEntryPoint();
        basic.setRealmName("shop");
        return new ProblemAuthenticationEntryPoint(writer, basic);
    }

    /** Only for the sample. The server listens on localhost only. */
    @Bean
    UserDetailsService users() {
        return new InMemoryUserDetailsManager(
                User.withUsername("kim").password("{noop}pw").roles("USER").build(),
                User.withUsername("lee").password("{noop}pw").roles("USER").build(),
                User.withUsername("admin").password("{noop}pw").roles("ADMIN").build());
    }
}
