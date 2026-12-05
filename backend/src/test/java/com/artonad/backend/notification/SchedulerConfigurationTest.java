package com.artonad.backend.notification;

import com.artonad.backend.escalation.EscalationScheduler;
import com.artonad.backend.escalation.EscalationService;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SchedulerConfigurationTest {

    private ApplicationContextRunner contextRunner() {

        DomainEventConsumer consumer =
            mock(DomainEventConsumer.class);

        DomainEventRetryService retry =
            mock(DomainEventRetryService.class);

        EscalationService escalation =
            mock(EscalationService.class);

        when(consumer.processNextEvent())
            .thenReturn(false);

        when(escalation.findCandidates())
            .thenReturn(List.of());

        return new ApplicationContextRunner()
            .withBean(
                DomainEventConsumer.class,
                () -> consumer
            )
            .withBean(
                DomainEventRetryService.class,
                () -> retry
            )
            .withBean(
                EscalationService.class,
                () -> escalation
            )
            .withUserConfiguration(
                NotificationScheduler.class,
                EscalationScheduler.class
            );
    }

    @Test
    void schedulersAreDisabledByDefault() {

        contextRunner().run(context -> {

            assertNull(context.getStartupFailure());

            assertTrue(
                context.getBeansOfType(
                    NotificationScheduler.class
                ).isEmpty()
            );

            assertTrue(
                context.getBeansOfType(
                    EscalationScheduler.class
                ).isEmpty()
            );
        });
    }

    @Test
    void enablingAutomationRegistersBothScheduledJobs() {

        contextRunner()
            .withPropertyValues(
                "artonad.automation.enabled=true"
            )
            .run(context -> {

                assertNull(context.getStartupFailure());

                assertNotNull(
                    context.getBean(
                        NotificationScheduler.class
                    )
                );

                assertNotNull(
                    context.getBean(
                        EscalationScheduler.class
                    )
                );

                var processor = context.getBean(
                    ScheduledAnnotationBeanPostProcessor.class
                );

                assertEquals(
                    2,
                    processor.getScheduledTasks().size()
                );
            });
    }
}