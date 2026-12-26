package io.github.dornol.webkit.webflux;

import java.net.InetSocketAddress;
import java.util.Locale;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.server.ServerWebExchange;

/** Values that web-kit keeps in the exchange. The attribute names are the same as with Spring MVC. */
final class Exchanges {

    /** Holds the code of the error response. Marks the request as recorded, too. */
    static final String CODE_ATTRIBUTE = "io.github.dornol.webkit.code";

    static final String TRACE_ID_ATTRIBUTE = "io.github.dornol.webkit.traceId";
    static final String USER_ATTRIBUTE = "io.github.dornol.webkit.user";

    private Exchanges() {
    }

    static @Nullable String traceId(ServerWebExchange exchange) {
        return exchange.getAttribute(TRACE_ID_ATTRIBUTE);
    }

    static String path(ServerWebExchange exchange) {
        return exchange.getRequest().getPath().value();
    }

    /** An address from a proxy header has not been resolved. */
    static @Nullable String address(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        if (remote == null) {
            return null;
        }
        return remote.getAddress() != null ? remote.getAddress().getHostAddress() : remote.getHostString();
    }

    /** WebFlux has no locale per thread, but the texts of web-kit are for the one of {@code LocaleContextHolder}. */
    static <T> T withLocale(ServerWebExchange exchange, Supplier<T> action) {
        LocaleContext previous = LocaleContextHolder.getLocaleContext();
        Locale locale = exchange.getLocaleContext().getLocale();
        LocaleContextHolder.setLocale(locale != null ? locale : Locale.getDefault());
        try {
            return action.get();
        }
        finally {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }
}
