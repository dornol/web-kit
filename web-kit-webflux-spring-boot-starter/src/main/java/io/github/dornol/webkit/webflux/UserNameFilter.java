package io.github.dornol.webkit.webflux;

import org.springframework.core.Ordered;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** Keeps the user name for the log line, which is written outside Spring Security. */
final class UserNameFilter implements WebFilter, Ordered {

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return exchange.getPrincipal()
                .doOnNext(user -> exchange.getAttributes().put(Exchanges.USER_ATTRIBUTE, user.getName()))
                .then(Mono.defer(() -> chain.filter(exchange)));
    }
}
