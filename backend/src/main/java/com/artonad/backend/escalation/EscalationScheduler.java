package com.artonad.backend.escalation;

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
public class EscalationScheduler {

    private static final Logger log =
        LoggerFactory.getLogger(
            EscalationScheduler.class);

    private final EscalationService service;

    public EscalationScheduler(
            EscalationService service) {

        this.service = service;
    }

    @Scheduled(fixedDelay = 30000)
    public void checkOverdueAssignments() {

        for (Long id : service.findCandidates()) {

            try {
                service.processAssignment(id);

            } catch (RuntimeException ex) {

                log.error(
                    "Escalation failed for assignment {}",
                    id,
                    ex
                );
            }
        }
    }
}