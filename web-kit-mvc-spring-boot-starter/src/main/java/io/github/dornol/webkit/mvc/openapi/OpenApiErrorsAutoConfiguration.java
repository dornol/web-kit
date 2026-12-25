package io.github.dornol.webkit.mvc.openapi;

import io.github.dornol.webkit.mvc.WebKitMvcAutoConfiguration;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration that adds error responses to the OpenAPI document. It backs off when the application replaces
 * the exception handler of web-kit, because the responses may look different then.
 */
@AutoConfiguration(after = WebKitMvcAutoConfiguration.class)
@ConditionalOnClass(GlobalOperationCustomizer.class)
@ConditionalOnBean(name = "webKitExceptionHandler")
@ConditionalOnBooleanProperty(name = ApiDocsClosedByDefault.PROPERTY)
public final class OpenApiErrorsAutoConfiguration {

    OpenApiErrorsAutoConfiguration() {
    }

    @Bean
    GlobalOperationCustomizer webKitErrorResponsesCustomizer() {
        return new ErrorResponsesCustomizer();
    }

    @Bean
    GlobalOpenApiCustomizer webKitErrorSchemaCustomizer() {
        return ErrorSchema::addTo;
    }
}
