package io.github.dornol.webkit.web.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.PeriodicTrigger;

/** Which method {@code @Scheduled} uses depends on its attributes and on Spring, so none may be forgotten. */
class ReportingTaskSchedulerTest {

    private static final Duration PERIOD = Duration.ofMillis(20);

    private final ThreadPoolTaskScheduler delegate = new ThreadPoolTaskScheduler();
    private final List<TaskErrorReport> reports = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() {
        delegate.initialize();
    }

    @AfterEach
    void stop() {
        delegate.shutdown();
    }

    static Stream<Named<BiConsumer<TaskScheduler, Runnable>>> repeating() {
        return Stream.of(
                Named.of("trigger", (scheduler, task) -> scheduler.schedule(task, new PeriodicTrigger(PERIOD))),
                Named.of("fixed rate", (scheduler, task) -> scheduler.scheduleAtFixedRate(task, PERIOD)),
                Named.of("fixed rate with start",
                        (scheduler, task) -> scheduler.scheduleAtFixedRate(task, Instant.now(), PERIOD)),
                Named.of("fixed delay", (scheduler, task) -> scheduler.scheduleWithFixedDelay(task, PERIOD)),
                Named.of("fixed delay with start",
                        (scheduler, task) -> scheduler.scheduleWithFixedDelay(task, Instant.now(), PERIOD)));
    }
    
    @ParameterizedTest
    @MethodSource("repeating")
    void everyFailureIsReportedAndTheTaskGoesOn(BiConsumer<TaskScheduler, Runnable> schedule) {
        schedule.accept(scheduler(), failing());

        await().atMost(Duration.ofSeconds(5)).until(() -> reports.size() > 2);
        assertThat(reports).allSatisfy(report -> assertThat(report.exception()).hasMessage("failed"));
    }

    @Test
    void failureOfASingleRunIsReported() {
        scheduler().schedule(failing(), Instant.now());

        await().atMost(Duration.ofSeconds(5)).until(() -> reports.size() == 1);
    }

    private TaskScheduler scheduler() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("reporter", (TaskErrorReporter) reports::add);
        return new ReportingTaskScheduler(delegate,
                new TaskErrors(beans.getBeanProvider(TaskErrorReporter.class), Duration.ZERO));
    }

    private static Runnable failing() {
        return () -> {
            throw new IllegalStateException("failed");
        };
    }
}
