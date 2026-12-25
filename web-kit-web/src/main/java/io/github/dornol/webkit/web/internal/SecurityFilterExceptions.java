package io.github.dornol.webkit.web.internal;

import java.util.Set;

/**
 * Exceptions that Spring Security's filters turn into a response. The catch-all handler throws them again, because
 * the filters sit outside Spring MVC and would otherwise never see them. Active only when Spring Security is present.
 *
 * @param types the exception types, including their subtypes
 */
public record SecurityFilterExceptions(Set<Class<? extends Exception>> types) {

    public boolean contains(Exception ex) {
        return types.stream().anyMatch(type -> type.isInstance(ex));
    }
}
