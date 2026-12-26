package io.github.dornol.webkit.web.internal;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.Environment;

/**
 * Keeps an error that happens again and again from causing an alert every time. The first one is passed on at once.
 * Those that follow are counted, and passed on as one when the interval is over.
 *
 * @param <R> the type of the reports
 */
public final class AlertThrottle<R> implements AutoCloseable {

    /** Sends a report that stands for a number of errors. */
    @FunctionalInterface
    public interface Sender<R> {

        void send(R report, int count);
    }

    private final long intervalMillis;
    private final Sender<R> sender;
    private final Map<Object, Repeated<R>> running = new HashMap<>();
    private final @Nullable ScheduledThreadPoolExecutor timer;

    /** Without an interval, every report is passed on. */
    public AlertThrottle(Duration interval, Sender<R> sender) {
        if (interval.isNegative()) {
            throw new IllegalArgumentException("web-kit.error-reports.interval must not be negative");
        }
        this.intervalMillis = interval.toMillis();
        this.sender = sender;
        // Has no thread until the first error.
        this.timer = intervalMillis == 0 ? null : new ScheduledThreadPoolExecutor(1, task -> {
            Thread thread = new Thread(task, "web-kit-alerts");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Not a properties class, because the one for tasks is needed before those can be created. */
    public static Duration interval(Environment environment) {
        return Binder.get(environment).bind("web-kit.error-reports.interval", Duration.class).orElse(Duration.ZERO);
    }

    /**
     * Tells apart where errors come from: the type of the root cause and the first place outside the JDK that threw it.
     * So a database that is down is one error, however many requests it breaks.
     */
    public static String origin(@Nullable Throwable exception) {
        if (exception == null) {
            return "";
        }
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        for (StackTraceElement frame : cause.getStackTrace()) {
            if (!frame.getClassName().matches("(java|javax|jdk|sun|com\\.sun)\\..*")) {
                return cause.getClass().getName() + " " + frame;
            }
        }
        return cause.getClass().getName();
    }

    public void add(Object key, R report) {
        if (timer != null) {
            synchronized (running) {
                Repeated<R> repeated = running.get(key);
                if (repeated != null) {
                    repeated.count++;
                    repeated.last = report;
                    return;
                }
                if (startInterval(key)) {
                    running.put(key, new Repeated<>());
                }
            }
        }
        sender.send(report, 1);
    }

    private boolean startInterval(Object key) {
        try {
            if (timer != null) {
                timer.schedule(() -> endInterval(key), intervalMillis, TimeUnit.MILLISECONDS);
            }
            return true;
        }
        catch (RejectedExecutionException ex) {
            // The application is shutting down.
            return false;
        }
    }

    private void endInterval(Object key) {
        R report;
        int count;
        synchronized (running) {
            Repeated<R> repeated = running.get(key);
            if (repeated == null || repeated.last == null || !startInterval(key)) {
                running.remove(key);
                return;
            }
            report = repeated.last;
            count = repeated.count;
            repeated.last = null;
            repeated.count = 0;
        }
        sender.send(report, count);
    }

    @Override
    public void close() {
        if (timer != null) {
            timer.shutdownNow();
        }
    }

    private static final class Repeated<R> {

        private int count;
        private @Nullable R last;
    }
}
