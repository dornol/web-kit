package io.github.dornol.webkit.mvc.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.mvc.WebKitMvcAutoConfiguration;
import io.github.dornol.webkit.web.WebKitWebAutoConfiguration;
import io.github.dornol.webkit.web.openapi.OpenApiErrorsAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

class OpenApiErrorsConditionTest {

    private static final String BEAN = "webKitErrorResponsesCustomizer";

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WebMvcAutoConfiguration.class, WebKitWebAutoConfiguration.class,
                    WebKitMvcAutoConfiguration.class,
                    OpenApiErrorsAutoConfiguration.class))
            .withPropertyValues("springdoc.api-docs.enabled=true");

    @Test
    void isActiveWithTheHandlerOfWebKit() {
        runner.run(context -> assertThat(context).hasNotFailed().hasBean(BEAN));
    }

    @Test
    void backsOffWhenTheApplicationReplacesTheHandler() {
        runner.withUserConfiguration(OwnHandler.class)
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(BEAN));
    }

    @Test
    void startsWithoutSpringdoc() {
        runner.withClassLoader(new FilteredClassLoader("org.springdoc", "io.swagger"))
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(BEAN));
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnHandler {

        @Bean
        ResponseEntityExceptionHandler ownHandler() {
            return new ResponseEntityExceptionHandler() {
            };
        }
    }
}
