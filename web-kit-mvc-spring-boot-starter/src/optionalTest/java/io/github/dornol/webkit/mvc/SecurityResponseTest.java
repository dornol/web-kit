package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Locale;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.BearerTokenError;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class SecurityResponseTest {

    private static ResultActions expectProblem(ResultActions result, int status, String code, String detail)
            throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.instance").isNotEmpty())
                .andExpect(jsonPath("$.properties").doesNotExist());
    }

    @Nested
    @SpringBootTest(classes = BearerApp.class)
    @AutoConfigureMockMvc
    class Bearer {

        @Autowired
        MockMvc mvc;

        @Autowired
        AuthenticationEntryPoint entryPoint;

        @Autowired
        ProblemResponseWriter writer;

        @Test
        void worksWithoutDelegate() throws Exception {
            var unauthorized = new MockHttpServletResponse();
            new ProblemAuthenticationEntryPoint(writer).commence(new MockHttpServletRequest("GET", "/me"),
                    unauthorized, new BadCredentialsException("secret detail"));
            assertThat(unauthorized.getStatus()).isEqualTo(401);
            assertThat(unauthorized.getHeader("WWW-Authenticate")).isNull();
            assertThat(unauthorized.getContentAsString()).contains("UNAUTHORIZED").doesNotContain("secret detail");

            var forbidden = new MockHttpServletResponse();
            new ProblemAccessDeniedHandler(writer).handle(new MockHttpServletRequest("GET", "/me"), forbidden,
                    new AccessDeniedException("secret detail"));
            assertThat(forbidden.getStatus()).isEqualTo(403);
            assertThat(forbidden.getContentAsString()).contains("FORBIDDEN").doesNotContain("secret detail");
        }

        @Test
        void leavesCommittedResponsesAlone() throws Exception {
            var response = new MockHttpServletResponse();
            response.setCommitted(true);
            entryPoint.commence(new MockHttpServletRequest(), response, new BadCredentialsException("x"));
            new ProblemAccessDeniedHandler(writer).handle(
                    new MockHttpServletRequest(), response, new AccessDeniedException("x"));
            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(response.getContentAsString()).isEmpty();
        }

        @Test
        void missingTokenIsUnauthorized() throws Exception {
            expectProblem(mvc.perform(get("/me")), 401, "UNAUTHORIZED", "Authentication is required")
                    .andExpect(jsonPath("$.instance").value("/me"))
                    .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")));
        }

        @Test
        void invalidTokenIsUnauthorized() throws Exception {
            expectProblem(mvc.perform(get("/me").header("Authorization", "Bearer broken")),
                    401, "UNAUTHORIZED", "Authentication is required")
                    .andExpect(header().string("WWW-Authenticate", startsWith("Bearer error=\"invalid_token\"")));
        }

        @Test
        void keepsStatusChosenByDelegate() throws Exception {
            var response = new MockHttpServletResponse();
            var error = new BearerTokenError("invalid_request", HttpStatus.BAD_REQUEST, "secret detail", null);

            entryPoint.commence(new MockHttpServletRequest("GET", "/me"), response,
                    new OAuth2AuthenticationException(error));

            assertThat(response.getStatus()).isEqualTo(400);
            assertThat(response.getContentAsString())
                    .contains("\"status\":400").contains("\"code\":\"BAD_REQUEST\"").doesNotContain("secret detail");
        }

        @Test
        void missingAuthorityIsForbidden() throws Exception {
            expectProblem(mvc.perform(get("/admin").with(jwt())), 403, "FORBIDDEN", "You do not have permission")
                    .andExpect(header().string("WWW-Authenticate", startsWith("Bearer error=\"insufficient_scope\"")));
            expectProblem(mvc.perform(get("/method").with(jwt())), 403, "FORBIDDEN", "You do not have permission");
        }

        @Test
        void usesLocaleOfRequest() throws Exception {
            expectProblem(mvc.perform(get("/me").header("Accept-Language", "ko").locale(Locale.KOREAN)),
                    401, "UNAUTHORIZED", "인증이 필요합니다");
        }
    }

    @Nested
    @SpringBootTest(classes = BasicApp.class,
            properties = {"spring.web.locale=ko", "spring.web.locale-resolver=fixed"})
    @AutoConfigureMockMvc
    class BasicWithFixedLocale {

        @Autowired
        MockMvc mvc;

        @Test
        void keepsBasicHeaderAlthoughDelegateSendsError() throws Exception {
            expectProblem(mvc.perform(get("/me")), 401, "UNAUTHORIZED", "인증이 필요합니다")
                    .andExpect(header().string("WWW-Authenticate", startsWith("Basic realm=\"test\"")));
        }

        @Test
        void wrongPasswordIsUnauthorized() throws Exception {
            expectProblem(mvc.perform(get("/me").header("Authorization", "Basic dXNlcjp3cm9uZw==")),
                    401, "UNAUTHORIZED", "인증이 필요합니다");
        }

        @Test
        void applicationBeanReplacesOnlyItsOwnType() throws Exception {
            expectProblem(mvc.perform(get("/admin").with(user("kim"))), 403, "FORBIDDEN", "권한이 없습니다");
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @Import(TestController.class)
    static class BearerApp {

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> {
                throw new BadJwtException("broken");
            };
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http, AuthenticationEntryPoint entryPoint,
                AccessDeniedHandler deniedHandler) throws Exception {
            return http
                    .authorizeHttpRequests(requests -> requests
                            .requestMatchers("/admin").hasRole("ADMIN").anyRequest().authenticated())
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
        ProblemAuthenticationEntryPoint entryPoint(ProblemResponseWriter writer) {
            var basic = new BasicAuthenticationEntryPoint();
            basic.setRealmName("test");
            return new ProblemAuthenticationEntryPoint(writer, basic);
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http, AuthenticationEntryPoint entryPoint,
                AccessDeniedHandler deniedHandler) throws Exception {
            return http
                    .authorizeHttpRequests(requests -> requests
                            .requestMatchers("/admin").hasRole("ADMIN").anyRequest().authenticated())
                    .httpBasic(basic -> basic.authenticationEntryPoint(entryPoint))
                    .exceptionHandling(handling -> handling
                            .authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                    .build();
        }
    }

    @RestController
    static class TestController {

        @GetMapping({"/me", "/admin"})
        String ok() {
            return "ok";
        }

        @GetMapping("/method")
        @PreAuthorize("hasRole('ADMIN')")
        public String method() {
            return "ok";
        }
    }
}
