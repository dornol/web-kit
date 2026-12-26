package com.example.shop;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dornol.webkit.core.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;

/** Clients see the code without its enum, so two enums must not share one. New enums are found by themselves. */
class ErrorCodesTest {

    @Test
    void codesAreUnique() throws Exception {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(ErrorCode.class));

        List<String> codes = new ArrayList<>();
        for (var candidate : scanner.findCandidateComponents("com.example.shop")) {
            Class<?> type = Class.forName(candidate.getBeanClassName());
            if (type.isEnum()) {
                for (Object constant : type.getEnumConstants()) {
                    codes.add(((ErrorCode) constant).code());
                }
            }
        }

        assertThat(codes).isNotEmpty().doesNotHaveDuplicates();
    }
}
