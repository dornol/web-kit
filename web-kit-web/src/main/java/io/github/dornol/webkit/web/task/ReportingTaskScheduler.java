package io.github.dornol.webkit.web.task;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ScheduledFuture;
import org.jspecify.annotations.Nullable;
import org.springframework.scheduling.SchedulingAwareRunnable;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;

/**
 * Reports errors and throws them again, so that the scheduler behind it still decides what happens next. Replacing the
 * error handler of the scheduler instead would hide the errors of tasks that run only once.
 */
final class ReportingTaskScheduler implements TaskScheduler {

    private final TaskScheduler delegate;
    private final TaskErrors errors;

    ReportingTaskScheduler(TaskScheduler delegate, TaskErrors errors) {
        this.delegate = delegate;
        this.errors = errors;
    }

    @Override
    public Clock getClock() {
        return delegate.getClock();
    }

    @Override
    public @Nullable ScheduledFuture<?> schedule(Runnable task, Trigger trigger) {
        return delegate.schedule(reporting(task), trigger);
    }

    @Override
    public ScheduledFuture<?> schedule(Runnable task, Instant startTime) {
        return delegate.schedule(reporting(task), startTime);
    }

    @Override
    public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Instant startTime, Duration period) {
        return delegate.scheduleAtFixedRate(reporting(task), startTime, period);
    }

    @Override
    public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Duration period) {
        return delegate.scheduleAtFixedRate(reporting(task), period);
    }

    @Override
    public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Instant startTime, Duration delay) {
        return delegate.scheduleWithFixedDelay(reporting(task), startTime, delay);
    }

    @Override
    public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Duration delay) {
        return delegate.scheduleWithFixedDelay(reporting(task), delay);
    }

    private Runnable reporting(Runnable task) {
        return new ReportingRunnable(task, errors);
    }

    /** Keeps the qualifier, with which {@code @Scheduled(scheduler = ...)} chooses the scheduler. */
    private record ReportingRunnable(Runnable task, TaskErrors errors) implements SchedulingAwareRunnable {

        @Override
        public void run() {
            try {
                task.run();
            }
            catch (RuntimeException | Error ex) {
                errors.report(task.toString(), ex);
                throw ex;
            }
        }

        @Override
        public boolean isLongLived() {
            return task instanceof SchedulingAwareRunnable aware && aware.isLongLived();
        }

        @Override
        public @Nullable String getQualifier() {
            return task instanceof SchedulingAwareRunnable aware ? aware.getQualifier() : null;
        }

        @Override
        public String toString() {
            return task.toString();
        }
    }
}
