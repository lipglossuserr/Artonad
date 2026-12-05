package com.artonad.backend.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(
    name = "artonad.automation.enabled",
    havingValue = "true"
)
public class NotificationScheduler {

    private static final Logger log =
        LoggerFactory.getLogger(NotificationScheduler.class);

    private final DomainEventConsumer consumer;
    private final DomainEventRetryService retryService;

    public NotificationScheduler(
            DomainEventConsumer consumer,
            DomainEventRetryService retryService) {

        this.consumer = consumer;
        this.retryService = retryService;
    }

    @Scheduled(fixedDelay = 10000)
    public void processEvents() {

        for (int i = 0; i < 50; i++) {

            try {

                if (!consumer.processNextEvent()) {
                    break;
                }

            } catch (DomainEventConsumer.EventProcessingException ex) {

                log.warn(
                    "Notification event {} failed",
                    ex.eventId()
                );

                try {
                    retryService.recordFailure(ex.eventId());
                } catch (RuntimeException retryError) {
                    log.error("Could not record event failure", retryError);
                    break;
                }

            } catch (RuntimeException ex) {

                log.error("Event polling failed", ex);
                break;
            }
        }
    }
}
