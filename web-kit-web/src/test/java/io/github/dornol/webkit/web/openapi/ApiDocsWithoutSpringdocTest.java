package io.github.dornol.webkit.web.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

/** springdoc is not on the classpath here. */
class ApiDocsWithoutSpringdocTest {

    @Test
    void doesNothing() {
        DeferredLogFactory logs = destination -> destination.get();
        MockEnvironment environment = new MockEnvironment();

        new ApiDocsClosedByDefault(logs).postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.containsProperty("springdoc.api-docs.enabled")).isFalse();
    }
}
