package io.github.dornol.webkit.test;

import io.github.dornol.webkit.core.ErrorCode;
import io.github.dornol.webkit.web.openapi.ApiErrors;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.util.ClassUtils;

/**
 * Finds mistakes with error codes that the compiler does not see. The classes are looked for in packages and those below
 * them, so new ones need no change of the test. No application has to be started.
 */
public final class ErrorCodeAssertions {

    private ErrorCodeAssertions() {
    }

    /**
     * Checks that no two errors have the same {@link ErrorCode#code()}. Clients, translations and metrics only know the
     * code, not its enum.
     *
     * @param basePackages where to look for enums that implement {@link ErrorCode}
     * @throws AssertionError if a code is used twice, or if there is no enum at all
     */
    public static void assertCodesAreUnique(String... basePackages) {
        Map<String, List<String>> owners = new TreeMap<>();
        for (Class<?> type : find(new AssignableTypeFilter(ErrorCode.class), basePackages)) {
            if (type.isEnum()) {
                for (Object constant : type.getEnumConstants()) {
                    owners.computeIfAbsent(((ErrorCode) constant).code(), code -> new ArrayList<>())
                            .add(type.getName() + "." + ((Enum<?>) constant).name());
                }
            }
        }
        if (owners.isEmpty()) {
            throw new AssertionError("No enum in " + List.of(basePackages) + " implements ErrorCode");
        }
        fail("Several errors have the same code:", owners.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .map(entry -> entry.getKey() + " in " + String.join(", ", entry.getValue())).toList());
    }

    /**
     * Checks that all codes in {@link ApiErrors} exist. With a wrong one, the OpenAPI document cannot be created.
     *
     * @param basePackages where to look for methods with {@link ApiErrors}
     * @throws AssertionError if a code does not exist, or if there is no such method at all
     */
    public static void assertApiErrorsExist(String... basePackages) {
        TypeFilter filter = (reader, factory) -> reader.getAnnotationMetadata()
                .hasAnnotatedMethods(ApiErrors.class.getName())
                || reader.getAnnotationMetadata().hasAnnotatedMethods(ApiErrors.List.class.getName());
        List<Class<?>> types = find(filter, basePackages);
        if (types.isEmpty()) {
            throw new AssertionError("No method in " + List.of(basePackages) + " has @ApiErrors");
        }
        List<String> mistakes = new ArrayList<>();
        for (Class<?> type : types) {
            for (Method method : type.getDeclaredMethods()) {
                if (!method.isBridge()) {
                    AnnotatedElementUtils.getMergedRepeatableAnnotations(method, ApiErrors.class, ApiErrors.List.class)
                            .forEach(errors -> check(type.getName() + "." + method.getName(), errors, mistakes));
                }
            }
        }
        fail("@ApiErrors has mistakes:", mistakes);
    }

    private static void check(String method, ApiErrors errors, List<String> mistakes) {
        ErrorCode[] all = errors.type().getEnumConstants();
        if (all == null) {
            mistakes.add(method + ": " + errors.type().getName() + " is not an enum");
            return;
        }
        List<String> existing = Arrays.stream(all).map(ErrorCode::code).toList();
        for (String code : errors.codes()) {
            if (!existing.contains(code)) {
                mistakes.add(method + ": " + errors.type().getName() + " does not have " + code);
            }
        }
    }

    private static void fail(String message, List<String> mistakes) {
        if (!mistakes.isEmpty()) {
            throw new AssertionError(message + "\n  " + String.join("\n  ", mistakes));
        }
    }

    private static List<Class<?>> find(TypeFilter filter, String... basePackages) {
        var scanner = new ClassPathScanningCandidateComponentProvider(false) {

            /** Interfaces may have the annotations of their controllers. */
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                return true;
            }
        };
        scanner.addIncludeFilter(filter);
        return Arrays.stream(basePackages).flatMap(name -> scanner.findCandidateComponents(name).stream())
                .map(definition -> String.valueOf(definition.getBeanClassName())).distinct().sorted()
                .<Class<?>>map(name -> ClassUtils.resolveClassName(name, null)).toList();
    }
}
