
package com.artonad.backend.analytics;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnalyticsServiceTest {

    @Mock
    private AnalyticsRepository analyticsRepository;

    @InjectMocks
    private AnalyticsService analyticsService;

    private OffsetDateTime from;
    private OffsetDateTime to;

    @BeforeEach
    void setUp() {
        from = OffsetDateTime.of(
                2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC
        );

        to = OffsetDateTime.of(
                2026, 1, 8, 0, 0, 0, 0, ZoneOffset.UTC
        );
    }

    @Test
    void shouldRejectDateRangeWhenFromIsAfterTo() {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> analyticsService.getSummary(to, from)
                );

        assertEquals(
                HttpStatus.BAD_REQUEST,
                exception.getStatusCode()
        );

        verifyNoInteractions(analyticsRepository);
    }

    @Test
    void shouldRejectDateRangeWhenFromEqualsTo() {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> analyticsService.getSummary(from, from)
                );

        assertEquals(
                HttpStatus.BAD_REQUEST,
                exception.getStatusCode()
        );

        verifyNoInteractions(analyticsRepository);
    }

    @Test
    void shouldReturnSummaryForValidDateRange() {

        when(analyticsRepository.getIncidentCounts(from, to))
                .thenReturn(Map.of(
                        "total_incidents", 10L,
                        "open_incidents", 6L,
                        "resolved_incidents", 4L
                ));

        when(analyticsRepository.getAverageAckMinutes(from, to))
                .thenReturn(12.5);

        when(analyticsRepository.getIncidentsByType(from, to))
                .thenReturn(List.of(
                        Map.of("type", "FIRE", "count", 6L)
                ));

        when(analyticsRepository.getIncidentsBySeverity(from, to))
                .thenReturn(List.of(
                        Map.of("severity", "HIGH", "count", 4L)
                ));

        Map<String, Object> result =
                analyticsService.getSummary(from, to);

        assertEquals(10L, result.get("totalReports"));
        assertEquals(10L, result.get("totalIncidents"));
        assertEquals(6L, result.get("openIncidents"));
        assertEquals(4L, result.get("resolvedIncidents"));
        assertEquals(12.5, result.get("avgAckMinutes"));

        verify(analyticsRepository).getIncidentCounts(from, to);
    }

    @Test
    void shouldAllowNullAverageAcknowledgmentTime() {

        when(analyticsRepository.getIncidentCounts(from, to))
                .thenReturn(Map.of(
                        "total_incidents", 0L,
                        "open_incidents", 0L,
                        "resolved_incidents", 0L
                ));

        when(analyticsRepository.getAverageAckMinutes(from, to))
                .thenReturn(null);

        when(analyticsRepository.getIncidentsByType(from, to))
                .thenReturn(List.of());

        when(analyticsRepository.getIncidentsBySeverity(from, to))
                .thenReturn(List.of());

        Map<String, Object> result =
                analyticsService.getSummary(from, to);

        assertNull(result.get("avgAckMinutes"));
        assertEquals(0L, result.get("totalIncidents"));
    }

    @Test
    void shouldReturnResponderWorkloadForValidDateRange() {

        List<Map<String, Object>> expected = List.of(
                Map.of(
                        "responderId", 1L,
                        "name", "Test Responder",
                        "assignedCount", 3L,
                        "completedCount", 2L,
                        "activeCount", 1L
                )
        );

        when(analyticsRepository.getResponderWorkload(from, to))
                .thenReturn(expected);

        List<Map<String, Object>> result =
                analyticsService.getResponderWorkload(from, to);

        assertEquals(expected, result);

        verify(analyticsRepository)
                .getResponderWorkload(from, to);
    }
}
