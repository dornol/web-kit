package io.github.dornol.webkit.web.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@ExtendWith(OutputCaptureExtension.class)
class TaskErrorReporterTest {

    private static final String JOBS = Jobs.class.getName();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TaskErrorAutoConfiguration.class,
                    TaskExecutionAutoConfiguration.class, TaskSchedulingAutoConfiguration.class))
            .withUserConfiguration(App.class);

    private final List<TaskErrorReport> reports = new CopyOnWriteArrayList<>();

    private ApplicationContextRunner reporting() {
        return runner.withBean(TaskErrorReporter.class, () -> reports::add);
    }

    private List<TaskErrorReport> reportsOf(String method) {
        return reports.stream().filter(report -> report.task().equals(JOBS + "." + method)).toList();
    }

    @Test
    void scheduledMethodsAreReportedAndGoOn(CapturedOutput output) {
        reporting().run(context -> {
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                assertThat(reportsOf("fixedRate")).hasSizeGreaterThan(2);
                assertThat(reportsOf("cron")).hasSizeGreaterThan(1);
                assertThat(reportsOf("once")).hasSize(1);
            });
            assertThat(reportsOf("fixedRate").get(0).exception()).isExactlyInstanceOf(IllegalStateException.class);
            assertThat(reportsOf("cron").get(0).exception()).as("checked").isExactlyInstanceOf(IOException.class);
            assertThat(reportsOf("works")).isEmpty();
            assertThat(output).contains("Unexpected error occurred in scheduled task");
        });
    }

    @Test
    void scheduledMethodsKeepTheirScheduler() {
        reporting().run(context -> {
            Jobs jobs = context.getBean(Jobs.class);
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(jobs.threads()).containsKeys("fixedRate", "works"));
            assertThat(jobs.threads().get("fixedRate")).startsWith("scheduling-");
            assertThat(jobs.threads().get("works")).startsWith("special-");
        });
    }

    @Test
    void asyncMethodsAreReportedOnTheUsualExecutor(CapturedOutput output) {
        reporting().run(context -> {
            Jobs jobs = context.getBean(Jobs.class);
            jobs.async("my secret");
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(reportsOf("async")).hasSize(1));

            assertThat(jobs.threads().get("async")).startsWith("task-");
            assertThat(reportsOf("async").get(0).toString()).doesNotContain("my secret");
            assertThat(output).contains("Unexpected exception occurred invoking async method");
        });
    }

    @Test
    void failingReporterDoesNotStopTheTaskOrOtherReporters(CapturedOutput output) {
        runner.withBean("broken", TaskErrorReporter.class, () -> report -> {
            throw new IllegalArgumentException("broken reporter");
        }).withBean("working", TaskErrorReporter.class, () -> reports::add).run(context -> {
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(reportsOf("fixedRate")).hasSizeGreaterThan(2));
            assertThat(output).contains("broken reporter", "failed");
        });
    }

    @Test
    void repeatedErrorsAreReportedTogether() {
        reporting().withPropertyValues("web-kit.error-reports.interval=1s").run(context -> {
            await().atMost(Duration.ofSeconds(5)).until(() -> reportsOf("fixedRate").size() == 2);
            assertThat(reportsOf("fixedRate").get(0).count()).isEqualTo(1);
            assertThat(reportsOf("fixedRate").get(1).count()).isGreaterThan(2);
            assertThat(reportsOf("cron")).isNotEmpty();
        });
    }

    @Test
    void changesNothingWithoutReporter() {
        runner.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(TaskErrorAutoConfiguration.class));
        reporting().withPropertyValues("web-kit.enabled=false").run(context ->
                assertThat(context).hasNotFailed().doesNotHaveBean(TaskErrorAutoConfiguration.class));
    }

    @Test
    void applicationWithItsOwnConfigurerCanUseTheHandler() {
        reporting().withUserConfiguration(OwnConfigurer.class).run(context -> {
            Jobs jobs = context.getBean(Jobs.class);
            jobs.async("a");
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(reportsOf("async")).hasSize(1));
            assertThat(jobs.threads().get("async")).startsWith("own-");
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @EnableAsync
    static class App {

        @Bean
        Jobs jobs() {
            return new Jobs();
        }

        @Bean(defaultCandidate = false)
        ThreadPoolTaskScheduler special() {
            ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
            scheduler.setThreadNamePrefix("special-");
            return scheduler;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnConfigurer {

        @Bean
        AsyncConfigurer ownConfigurer(AsyncUncaughtExceptionHandler handler) {
            return new AsyncConfigurer() {
                @Override
                public SimpleAsyncTaskExecutor getAsyncExecutor() {
                    return new SimpleAsyncTaskExecutor("own-");
                }

                @Override
                public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
                    return handler;
                }
            };
        }
    }

    static class Jobs {

        final Map<String, String> threads = new ConcurrentHashMap<>();

        Map<String, String> threads() {
            return threads;
        }

        private void ran(String name) {
            threads.put(name, Thread.currentThread().getName());
        }

        @Scheduled(fixedRate = 50)
        public void fixedRate() {
            ran("fixedRate");
            throw new IllegalStateException("failed");
        }

        @Scheduled(cron = "* * * * * *")
        public void cron() throws IOException {
            throw new IOException("failed");
        }

        @Scheduled(initialDelay = 1)
        public void once() {
            throw new IllegalStateException("failed");
        }

        @Scheduled(fixedDelay = 50, scheduler = "special")
        public void works() {
            ran("works");
        }

        @Async
        public void async(String value) {
            ran("async");
            throw new IllegalStateException("failed");
        }
    }
}
