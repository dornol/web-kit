package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.web.WebKitWebAutoConfiguration;
import io.github.dornol.webkit.web.internal.ExceptionMapper;
import io.github.dornol.webkit.web.internal.SecurityFilterExceptions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

class WebKitMvcAutoConfigurationTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ErrorMvcAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
                    WebMvcAutoConfiguration.class, WebKitWebAutoConfiguration.class,
                    WebKitMvcAutoConfiguration.class));

    @Test
    void registersHandlerWithoutOptionalBeans() {
        runner.run(context -> assertThat(context).hasNotFailed()
                .hasSingleBean(WebKitExceptionHandler.class)
                .doesNotHaveBean(ExceptionMapper.class)
                .doesNotHaveBean(SecurityFilterExceptions.class));
    }

    @Test
    void replacesProblemDetailsHandlerOfBoot() {
        runner.withPropertyValues("spring.mvc.problemdetails.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(ResponseEntityExceptionHandler.class)
                        .hasSingleBean(WebKitExceptionHandler.class));
    }

    @Test
    void canBeDisabled() {
        runner.withPropertyValues("web-kit.enabled=false")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(WebKitExceptionHandler.class));
    }

    @Test
    void backsOffWhenApplicationHasItsOwnHandler() {
        runner.withUserConfiguration(OwnHandlerConfiguration.class)
                .run(context -> assertThat(context).hasSingleBean(ResponseEntityExceptionHandler.class)
                        .doesNotHaveBean(WebKitExceptionHandler.class));
    }

    @Test
    void replacesErrorControllerOfBoot() {
        runner.run(context -> assertThat(context).hasNotFailed().hasSingleBean(ErrorController.class)
                .hasSingleBean(ProblemErrorController.class));
        runner.withPropertyValues("web-kit.enabled=false")
                .run(context -> assertThat(context).hasSingleBean(ErrorController.class)
                        .doesNotHaveBean(ProblemErrorController.class));
    }

    @Test
    void backsOffWhenApplicationHasItsOwnErrorController() {
        runner.withBean("ownErrorController", ErrorController.class, () -> new ErrorController() { })
                .run(context -> assertThat(context).hasSingleBean(ErrorController.class)
                        .doesNotHaveBean(ProblemErrorController.class));
    }

    @Test
    void startsWithoutErrorAutoConfigurationOfBoot() {
        new WebApplicationContextRunner().withConfiguration(AutoConfigurations.of(
                        WebMvcAutoConfiguration.class, WebKitWebAutoConfiguration.class,
                    WebKitMvcAutoConfiguration.class))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void isInactiveOutsideServletApplications() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(WebKitWebAutoConfiguration.class,
                    WebKitMvcAutoConfiguration.class))
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(WebKitExceptionHandler.class));
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnHandlerConfiguration {
        @Bean
        OwnHandler ownHandler() {
            return new OwnHandler();
        }
    }

    @ControllerAdvice
    static class OwnHandler extends ResponseEntityExceptionHandler {
    }
}
