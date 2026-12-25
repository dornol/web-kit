package io.github.dornol.webkit.web.task;

import io.github.dornol.webkit.web.internal.AlertThrottle;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.aop.interceptor.SimpleAsyncUncaughtExceptionHandler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.SchedulingConfigurer;

/**
 * Auto-configuration that reports errors of scheduled and asynchronous methods. It is active when the application has a
 * {@link TaskErrorReporter} bean.
 */
@AutoConfiguration(before = TaskExecutionAutoConfiguration.class)
@ConditionalOnBean(TaskErrorReporter.class)
@ConditionalOnBooleanProperty(name = "web-kit.enabled", matchIfMissing = true)
public final class TaskErrorAutoConfiguration {

    TaskErrorAutoConfiguration() {
    }

    @Bean
    static TaskErrors webKitTaskErrors(ObjectProvider<TaskErrorReporter> reporters, Environment environment) {
        return new TaskErrors(reporters, AlertThrottle.interval(environment));
    }

    /** Runs last, because the application may set its own scheduler in the same way. */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    static SchedulingConfigurer webKitSchedulingConfigurer(TaskErrors errors) {
        return registrar -> {
            TaskScheduler scheduler = registrar.getScheduler();
            if (scheduler != null) {
                registrar.setTaskScheduler(new ReportingTaskScheduler(scheduler, errors));
            }
        };
    }

    /** Applications with their own {@link AsyncConfigurer} can return this one from it. */
    @Bean
    @ConditionalOnMissingBean
    static AsyncUncaughtExceptionHandler webKitAsyncUncaughtExceptionHandler(TaskErrors errors) {
        AsyncUncaughtExceptionHandler log = new SimpleAsyncUncaughtExceptionHandler();
        return (exception, method, params) -> {
            log.handleUncaughtException(exception, method, params);
            errors.report(method.getDeclaringClass().getName() + "." + method.getName(), exception);
        };
    }

    /**
     * Spring allows only one of these. It has no executor, so the usual one is used: Spring Boot adds its own to every
     * configurer without one.
     */
    @Bean
    @ConditionalOnMissingBean(AsyncConfigurer.class)
    static AsyncConfigurer webKitAsyncConfigurer(AsyncUncaughtExceptionHandler handler) {
        return new AsyncConfigurer() {
            @Override
            public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
                return handler;
            }
        };
    }
}
