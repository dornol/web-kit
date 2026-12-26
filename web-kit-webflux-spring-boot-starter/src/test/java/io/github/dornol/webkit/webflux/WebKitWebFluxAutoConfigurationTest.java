package io.github.dornol.webkit.webflux;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.web.WebKitWebAutoConfiguration;
import io.github.dornol.webkit.web.guard.IdempotencyStoreAutoConfiguration;
import io.github.dornol.webkit.web.guard.Idempotent;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.codec.autoconfigure.CodecsAutoConfiguration;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.boot.webflux.autoconfigure.WebFluxAutoConfiguration;
import org.springframework.boot.webflux.autoconfigure.error.ErrorWebFluxAutoConfiguration;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

class WebKitWebFluxAutoConfigurationTest {

    private final ReactiveWebApplicationContextRunner runner = new ReactiveWebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(CodecsAutoConfiguration.class, WebFluxAutoConfiguration.class,
                    ErrorWebFluxAutoConfiguration.class, WebKitWebAutoConfiguration.class,
                    WebKitWebFluxAutoConfiguration.class, RequestLoggingAutoConfiguration.class));

    @Test
    void replacesTheHandlerOfSpringBoot() {
        runner.run(context -> assertThat(context).hasNotFailed().getBean(ErrorWebExceptionHandler.class)
                .isInstanceOf(WebKitExceptionHandler.class));
    }

    @Test
    void canBeTurnedOff() {
        runner.withPropertyValues("web-kit.enabled=false").run(context -> assertThat(context).hasNotFailed()
                .doesNotHaveBean(WebKitExceptionHandler.class).hasSingleBean(ErrorWebExceptionHandler.class));
    }

    @Test
    void handlerOfTheApplicationWins() {
        ErrorWebExceptionHandler own = (exchange, ex) -> Mono.empty();
        runner.withBean("own", ErrorWebExceptionHandler.class, () -> own)
                .run(context -> assertThat(context).hasNotFailed().getBean(ErrorWebExceptionHandler.class)
                        .isSameAs(own));
    }

    @Test
    void withoutStoreOnlyApplicationsThatNeedItFail() {
        var idempotency = runner.withConfiguration(AutoConfigurations.of(
                IdempotencyStoreAutoConfiguration.class, IdempotencyAutoConfiguration.class));

        idempotency.run(context -> assertThat(context).hasNotFailed());
        idempotency.withBean(PayController.class).run(context -> assertThat(context).hasFailed()
                .getFailure().hasMessageContaining("needs a store"));
        idempotency.withBean(PayController.class).withPropertyValues("web-kit.idempotency.store=memory")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @RestController
    static class PayController {

        @Idempotent
        @PostMapping("/pay")
        String pay() {
            return "ok";
        }
    }

    @Test
    void requestLoggingIsOptIn() {
        runner.run(context -> assertThat(context).doesNotHaveBean(RequestLoggingHandler.class));
        runner.withPropertyValues("web-kit.request-logging.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(RequestLoggingHandler.class)
                        .doesNotHaveBean(UserNameFilter.class));
    }
}
