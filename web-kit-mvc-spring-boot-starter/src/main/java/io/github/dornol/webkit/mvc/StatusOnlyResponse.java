package io.github.dornol.webkit.mvc;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

/** Lets a delegate choose the status and headers, but keeps {@code sendError} from ending the response. */
final class StatusOnlyResponse extends HttpServletResponseWrapper {

    StatusOnlyResponse(HttpServletResponse response) {
        super(response);
    }

    @Override
    public void sendError(int status) {
        setStatus(status);
    }

    @Override
    public void sendError(int status, String message) {
        setStatus(status);
    }
}
