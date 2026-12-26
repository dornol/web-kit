package io.github.dornol.webkit.web;

/**
 * Is told about every 5xx response, for example to send an alert. Applications register implementations as beans.
 *
 * <p>It is called once per failed request, on the request thread and before the response is written, so slow work
 * belongs on another thread. With {@code web-kit.error-reports.interval}, errors that repeat are reported together
 * later. Exceptions it throws are logged and do not change the response.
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
