package io.github.dornol.webkit.mvc.task;

/**
 * Is told when a {@code @Scheduled} method or a {@code void} method with {@code @Async} fails, for example to send an
 * alert. Applications register implementations as beans.
 *
 * <p>It is called on the thread of the task. Exceptions it throws are logged and change nothing else.
 */
@FunctionalInterface
public interface TaskErrorReporter {

    /**
     * Reports an error.
     *
     * @param report what happened
     */
    void report(TaskErrorReport report);
}
