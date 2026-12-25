package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockUser;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.annotation.method.configuration.EnableReactiveMethodSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.MapReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.BearerTokenError;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authentication.HttpBasicServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.HttpStatusServerAccessDeniedHandler;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.test.web.reactive.server.WebTestClient.ResponseSpec;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

class SecurityResponseTest {

    private static void expectProblem(ResponseSpec response, String path, int status, String code, String detail) {
        response.expectStatus().isEqualTo(status).expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.status").isEqualTo(status).jsonPath("$.code").isEqualTo(code)
                .jsonPath("$.detail").isEqualTo(detail).jsonPath("$.title").isNotEmpty()
                .jsonPath("$.instance").isEqualTo(path);
    }

    @Nested
    @SpringBootTest(classes = BearerApp.class)
    @AutoConfigureWebTestClient
    class Bearer {

        @Autowired
        WebTestClient client;

        @Autowired
        ServerAuthenticationEntryPoint entryPoint;

        @Autowired
        ProblemResponseWriter writer;

        @Test
        void worksWithoutDelegate() {
            var unauthorized = MockServerWebExchange.from(MockServerHttpRequest.get("/me"));
            new ProblemAuthenticationEntryPoint(writer)
                    .commence(unauthorized, new BadCredentialsException("secret detail")).block();
            assertThat(unauthorized.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(unauthorized.getResponse().getHeaders().getFirst("WWW-Authenticate")).isNull();
            assertThat(unauthorized.getResponse().getBodyAsString().block())
                    .contains("UNAUTHORIZED").doesNotContain("secret detail");

            var forbidden = MockServerWebExchange.from(MockServerHttpRequest.get("/me"));
            new ProblemAccessDeniedHandler(writer)
                    .handle(forbidden, new AccessDeniedException("secret detail")).block();
            assertThat(forbidden.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
            assertThat(forbidden.getResponse().getBodyAsString().block())
                    .contains("FORBIDDEN").doesNotContain("secret detail");
        }

        /** Some delegates write a body of their own, which would be a second one. */
        @Test
        void ignoresTheBodyOfTheDelegate() {
            var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/me"));
            new ProblemAccessDeniedHandler(writer, new HttpStatusServerAccessDeniedHandler(HttpStatus.FORBIDDEN))
                    .handle(exchange, new AccessDeniedException("secret detail")).block();
            assertThat(exchange.getResponse().getBodyAsString().block())
                    .startsWith("{").contains("FORBIDDEN").doesNotContain("secret detail");
            assertThat(exchange.getResponse().getHeaders().getContentType())
                    .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        }

        @Test
        void leavesCommittedResponsesAlone() {
            var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/me"));
            exchange.getResponse().setComplete().block();
            entryPoint.commence(exchange, new BadCredentialsException("x")).block();
            assertThat(exchange.getResponse().getStatusCode()).isNull();
        }

        @Test
        void unauthorized() {
            ResponseSpec missing = client.get().uri("/me").header("Accept-Language", "en").exchange();
            missing.expectHeader().valueMatches("WWW-Authenticate", "Bearer" + ".*");
            expectProblem(missing, "/me", 401, "UNAUTHORIZED", "Authentication is required");

            ResponseSpec invalid = client.get().uri("/me").header("Authorization", "Bearer broken")
                    .header("Accept-Language", "en").exchange();
            invalid.expectHeader().valueMatches("WWW-Authenticate", "Bearer error=\"invalid_token\"" + ".*");
            expectProblem(invalid, "/me", 401, "UNAUTHORIZED", "Authentication is required");
        }

        @Test
        void missingAuthorityIsForbidden() {
            for (String path : new String[] {"/admin", "/method"}) {
                ResponseSpec response = client.mutateWith(mockJwt()).get().uri(path)
                        .header("Accept-Language", "en").exchange();
                response.expectHeader()
                        .valueMatches("WWW-Authenticate", "Bearer error=\"insufficient_scope\"" + ".*");
                expectProblem(response, path, 403, "FORBIDDEN", "You do not have permission");
            }
        }

        @Test
        void usesLocaleOfRequest() {
            expectProblem(client.get().uri("/me").header("Accept-Language", "ko").exchange(),
                    "/me", 401, "UNAUTHORIZED", "인증이 필요합니다");
        }

        @Test
        void keepsStatusChosenByDelegate() {
            var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/me"));
            var error = new BearerTokenError("invalid_request", HttpStatus.BAD_REQUEST, "secret detail", null);

            entryPoint.commence(exchange, new OAuth2AuthenticationException(error)).block();

            assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(exchange.getResponse().getBodyAsString().block())
                    .contains("\"code\":\"BAD_REQUEST\"").doesNotContain("secret detail");
        }
    }

    @Nested
    @SpringBootTest(classes = BasicApp.class,
            properties = {"spring.web.locale=ko", "spring.web.locale-resolver=fixed"})
    @AutoConfigureWebTestClient
    class BasicWithFixedLocale {

        @Autowired
        WebTestClient client;

        @Test
        void keepsHeaderOfTheDelegate() {
            ResponseSpec response = client.get().uri("/me").exchange();
            response.expectHeader().valueMatches("WWW-Authenticate", "Basic realm=\"test\"" + ".*");
            expectProblem(response, "/me", 401, "UNAUTHORIZED", "인증이 필요합니다");
        }

        @Test
        void applicationBeanReplacesOnlyItsOwnType() {
            expectProblem(client.mutateWith(mockUser("kim")).get().uri("/admin").exchange(),
                    "/admin", 403, "FORBIDDEN", "권한이 없습니다");
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableReactiveMethodSecurity
    @Import(TestController.class)
    static class BearerApp {

        @Bean
        ReactiveJwtDecoder jwtDecoder() {
            return token -> Mono.error(new BadJwtException("broken"));
        }

        @Bean
        SecurityWebFilterChain chain(ServerHttpSecurity http, ServerAuthenticationEntryPoint entryPoint,
                ServerAccessDeniedHandler deniedHandler) {
            return http
                    .authorizeExchange(exchanges -> exchanges
                            .pathMatchers("/admin").hasRole("ADMIN").anyExchange().authenticated())
                    .oauth2ResourceServer(server -> server.jwt(jwt -> { })
                            .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                    .exceptionHandling(handling -> handling
                            .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                    .build();
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(TestController.class)
    static class BasicApp {

        @Bean
        MapReactiveUserDetailsService users() {
            return new MapReactiveUserDetailsService(User.withUsername("kim").password("{noop}pw").build());
        }

        @Bean
        ProblemAuthenticationEntryPoint entryPoint(ProblemResponseWriter writer) {
            var basic = new HttpBasicServerAuthenticationEntryPoint();
            basic.setRealm("test");
            return new ProblemAuthenticationEntryPoint(writer, basic);
        }

        @Bean
        SecurityWebFilterChain chain(ServerHttpSecurity http, ServerAuthenticationEntryPoint entryPoint,
                ServerAccessDeniedHandler deniedHandler) {
            return http
                    .authorizeExchange(exchanges -> exchanges
                            .pathMatchers("/admin").hasRole("ADMIN").anyExchange().authenticated())
                    .httpBasic(basic -> basic.authenticationEntryPoint(entryPoint))
                    .exceptionHandling(handling -> handling
                            .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                    .build();
        }
    }

    @RestController
    static class TestController {

        @GetMapping({"/me", "/admin"})
        Mono<String> ok() {
            return Mono.just("ok");
        }

        @GetMapping("/method")
        @PreAuthorize("hasRole('ADMIN')")
        public Mono<String> method() {
            return Mono.just("ok");
        }
    }
}
