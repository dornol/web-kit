package io.github.dornol.webkit.mvc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootVersion;

/** {@code -PtestBootVersion}으로 고른 버전이 실제 테스트 classpath에 적용되는지 확인한다. */
class BootVersionTest {

    @Test
    void usesRequestedBootVersion() {
        assertThat(SpringBootVersion.getVersion())
                .isEqualTo(System.getProperty("webkit.test.boot-version"));
    }
}
