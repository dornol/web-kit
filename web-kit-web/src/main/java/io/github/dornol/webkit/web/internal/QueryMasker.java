package io.github.dornol.webkit.web.internal;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Replaces the values of sensitive query parameters. */
public final class QueryMasker {

    private static final Set<String> ALWAYS_MASKED = Set.of(
            "password", "token", "access_token", "refresh_token", "id_token", "secret", "client_secret",
            "api_key", "apikey", "code", "state");

    private final Set<String> names = new HashSet<>(ALWAYS_MASKED);

    public QueryMasker(Collection<String> additionalNames) {
        additionalNames.forEach(name -> names.add(name.toLowerCase(Locale.ROOT)));
    }

    public String mask(String query) {
        return Arrays.stream(query.split("&")).map(this::maskParameter).collect(Collectors.joining("&"));
    }

    private String maskParameter(String parameter) {
        int equals = parameter.indexOf('=');
        if (equals < 0) {
            return parameter;
        }
        String name = parameter.substring(0, equals);
        return names.contains(decode(name).toLowerCase(Locale.ROOT)) ? name + "=***" : parameter;
    }

    /** Servers decode names, so {@code pass%77ord} is the password, too. */
    private static String decode(String name) {
        try {
            return URLDecoder.decode(name, StandardCharsets.UTF_8);
        }
        catch (IllegalArgumentException ex) {
            return name;
        }
    }
}
