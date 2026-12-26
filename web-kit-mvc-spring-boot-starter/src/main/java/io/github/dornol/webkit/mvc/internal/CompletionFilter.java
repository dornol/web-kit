package io.github.dornol.webkit.mvc.internal;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Is told once when a request is finished: after the asynchronous part, and after the error dispatch, which decides the
 * status and the code of errors outside Spring MVC.
 */
public abstract class CompletionFilter extends OncePerRequestFilter {

    /** Set by the error handling of web-kit. */
    protected static final String CODE_ATTRIBUTE = "io.github.dornol.webkit.code";

    /** Set by the trace id filter of web-kit. */
    protected static final String TRACE_ID_ATTRIBUTE = "io.github.dornol.webkit.traceId";

    private final String attribute = getClass().getName() + ".COMPLETION";

    /** What to do at the end of a request. */
    @FunctionalInterface
    protected interface Completion {

        void finish(HttpServletRequest request, HttpServletResponse response);
    }

    /** Returns what to do at the end, or {@code null} for nothing. */
    protected abstract @Nullable Completion start(HttpServletRequest request);

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getDispatcherType() == DispatcherType.ERROR) {
            finishErrorDispatch(request, response, chain);
            return;
        }
        Completion completion = start(request);
        if (completion == null) {
            chain.doFilter(request, response);
            return;
        }
        Pending pending = new Pending(completion);
        request.setAttribute(attribute, pending);
        SendErrorDetector detector = new SendErrorDetector(response);
        boolean completed = false;
        try {
            chain.doFilter(request, detector);
            completed = true;
        }
        finally {
            if (request.isAsyncStarted()) {
                request.getAsyncContext().addListener(new CompletionListener(pending, request, response));
            }
            // Tomcat reports a response as committed after sendError, so that has to be ruled out first.
            else if (!detector.sendErrorCalled && (completed || response.isCommitted())) {
                pending.finish(request, response);
            }
            // Otherwise the container dispatches to the error page next.
        }
    }

    private void finishErrorDispatch(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        }
        finally {
            if (request.getAttribute(attribute) instanceof Pending pending && !request.isAsyncStarted()) {
                pending.finish(request, response);
            }
        }
    }

    private static final class Pending {

        private final Completion completion;
        private final AtomicBoolean finished = new AtomicBoolean();

        Pending(Completion completion) {
            this.completion = completion;
        }

        void finish(HttpServletRequest request, HttpServletResponse response) {
            if (finished.compareAndSet(false, true)) {
                completion.finish(request, response);
            }
        }
    }

    private static final class SendErrorDetector extends HttpServletResponseWrapper {

        private boolean sendErrorCalled;

        SendErrorDetector(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void sendError(int status) throws IOException {
            super.sendError(status);
            sendErrorCalled = true;
        }

        @Override
        public void sendError(int status, String message) throws IOException {
            super.sendError(status, message);
            sendErrorCalled = true;
        }
    }

    private static final class CompletionListener implements AsyncListener {

        private final Pending pending;
        private final HttpServletRequest request;
        private final HttpServletResponse response;

        CompletionListener(Pending pending, HttpServletRequest request, HttpServletResponse response) {
            this.pending = pending;
            this.request = request;
            this.response = response;
        }

        @Override
        public void onComplete(AsyncEvent event) {
            pending.finish(request, response);
        }

        @Override
        public void onStartAsync(AsyncEvent event) {
            // Starting again drops the listeners.
            event.getAsyncContext().addListener(this);
        }

        @Override
        public void onTimeout(AsyncEvent event) {
        }

        @Override
        public void onError(AsyncEvent event) {
        }
    }
}
