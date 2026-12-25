package io.github.dornol.webkit.web.internal;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

/** Tells failures of other servers, called with RestClient or RestTemplate, from bugs of this one. */
public final class RemoteCallErrors {

    private RemoteCallErrors() {
    }

    /**
     * Returns the status to answer with, or {@code null} if the other server is not to blame. A 4xx from there usually
     * means that this server has sent a wrong request.
     */
    public static @Nullable HttpStatus status(Exception ex) {
        if (!(ex instanceof RestClientException)) {
            return null;
        }
        if (hasCause(ex, RemoteCallErrors::isTimeout)) {
            return HttpStatus.GATEWAY_TIMEOUT;
        }
        // A connection that breaks while the body is read is not reported as ResourceAccessException.
        return ex instanceof ResourceAccessException || ex instanceof HttpServerErrorException
                || hasCause(ex, RemoteCallErrors::isNetworkError) ? HttpStatus.BAD_GATEWAY : null;
    }

    /**
     * SocketTimeoutException is an InterruptedIOException, and so are the timeouts of Apache HttpClient. Those of Netty
     * have nothing in common with the others.
     */
    static boolean isTimeout(Throwable ex) {
        String name = ex.getClass().getName();
        return ex instanceof InterruptedIOException || ex instanceof HttpTimeoutException
                || ex instanceof TimeoutException || name.startsWith("io.netty.handler.timeout.")
                || name.equals("io.netty.channel.ConnectTimeoutException");
    }

    /** The exceptions of Jackson 2 are IOExceptions, too, but mean that the class does not fit the JSON. */
    private static boolean isNetworkError(Throwable ex) {
        return ex instanceof IOException && !ex.getClass().getName().startsWith("com.fasterxml.jackson.");
    }

    static boolean hasCause(Throwable ex, Predicate<Throwable> condition) {
        Throwable current = ex;
        while (current != null) {
            if (condition.test(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
