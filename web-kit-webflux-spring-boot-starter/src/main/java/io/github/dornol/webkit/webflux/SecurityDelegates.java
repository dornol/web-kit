package io.github.dornol.webkit.webflux;

import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;

/**
 * Delegates of the default security beans.
 *
 * @param entryPoint delegate for 401
 * @param accessDeniedHandler delegate for 403
 */
record SecurityDelegates(ServerAuthenticationEntryPoint entryPoint, ServerAccessDeniedHandler accessDeniedHandler) {
}
