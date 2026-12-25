package io.github.dornol.webkit.mvc;

import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * Delegates of the default security beans.
 *
 * @param entryPoint delegate for 401
 * @param accessDeniedHandler delegate for 403
 */
record SecurityDelegates(AuthenticationEntryPoint entryPoint, AccessDeniedHandler accessDeniedHandler) {
}
