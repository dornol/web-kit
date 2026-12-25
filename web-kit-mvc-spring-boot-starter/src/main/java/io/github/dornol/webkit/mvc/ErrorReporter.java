package io.github.dornol.webkit.mvc;

/**
 * Is told about every 5xx response, for example to send an alert. Applications register implementations as beans.
 *
 * <p>It is called once per failed request, on the request thread and before the response is written, so slow work
 * belongs on another thread. Exceptions it throws are logged and do not change the response.
 */
@FunctionalInterface
public interface ErrorReporter {

    /**
     * Reports an error.
     *
     * @param report what happened
     */
    void report(ErrorReport report);
}
