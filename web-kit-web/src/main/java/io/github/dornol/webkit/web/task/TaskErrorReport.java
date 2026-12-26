package io.github.dornol.webkit.web.task;

import org.jspecify.annotations.Nullable;

/**
 * A failed task and its cause. The arguments of {@code @Async} methods are left out on purpose, because they may
 * contain secrets.
 *
 * @param task the class and the method, such as {@code com.example.OrderJob.cleanUp}
 * @param exception the exception
 * @param traceId the trace id, or {@code null} if there is none on the thread of the task
 * @param count how many errors this report stands for. More than 1 only with
 *     {@code web-kit.error-reports.interval}; the other values are those of the last one then
 */
public record TaskErrorReport(String task, Throwable exception, @Nullable String traceId, int count) {

    /**
     * Creates a report of a single error.
     *
     * @param task the class and the method, such as {@code com.example.OrderJob.cleanUp}
     * @param exception the exception
     * @param traceId the trace id, or {@code null} if there is none on the thread of the task
     */
    public TaskErrorReport(String task, Throwable exception, @Nullable String traceId) {
        this(task, exception, traceId, 1);
    }
}
