package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.web.WebKitWebAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;

/** Removes one optional dependency at a time. */
class MissingDependencyTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    WebMvcAutoConfiguration.class, WebKitWebAutoConfiguration.class,
                    WebKitMvcAutoConfiguration.class));

    @Test
    void registersEveryIntegrationWhenAllArePresent() {
        runner.run(context -> assertThat(context).hasNotFailed()
                .hasBean("webKitConstraintViolationMapper")
                .hasBean("webKitDataAccessExceptionMapper")
                .hasBean("webKitUnknownPropertyMapper")
                .hasBean("webKitErrorMetrics")
                .hasBean("webKitSecurityFilterExceptions")
                .hasSingleBean(ProblemAuthenticationEntryPoint.class)
                .hasSingleBean(ProblemAccessDeniedHandler.class)
                .hasBean("webKitBearerTokenDelegates"));
    }

    @ParameterizedTest
    @CsvSource({"jakarta.validation, webKitConstraintViolationMapper",
            "org.springframework.dao, webKitDataAccessExceptionMapper",
            "org.springframework.data, webKitUnknownPropertyMapper",
            "io.micrometer.core, webKitErrorMetrics",
            "org.springframework.security, webKitSecurityFilterExceptions",
            "org.springframework.security, webKitAuthenticationEntryPoint",
            "org.springframework.security.oauth2, webKitBearerTokenDelegates"})
    void startsWithoutOneOfThem(String missingPackage, String missingBean) {
        runner.withClassLoader(new FilteredClassLoader(missingPackage))
                .run(context -> assertThat(context).hasNotFailed()
                        .hasSingleBean(WebKitExceptionHandler.class)
                        .doesNotHaveBean(missingBean));
    }
}
