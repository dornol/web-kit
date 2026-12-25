package io.github.dornol.webkit.mvc.logging;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/** Keeps the user name for the filter, which sits outside Spring Security and cannot see it. */
final class UserNameInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String user = request.getRemoteUser();
        if (user != null) {
            request.setAttribute(RequestLoggingFilter.USER_ATTRIBUTE, user);
        }
        return true;
    }
}
