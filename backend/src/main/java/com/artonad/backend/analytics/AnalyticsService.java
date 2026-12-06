
package com.artonad.backend.analytics;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AnalyticsService {

    private final AnalyticsRepository analyticsRepository;

    public AnalyticsService(AnalyticsRepository analyticsRepository) {
        this.analyticsRepository = analyticsRepository;
    }

    // 1. Get the complete analytics summary
    public Map<String, Object> getSummary(
            OffsetDateTime from,
            OffsetDateTime to) {

        DateRange range = normalizeDateRange(from, to);

        // Retrieve the incident counts
        Map<String, Object> counts =
                analyticsRepository.getIncidentCounts(
                        range.from(),
                        range.to()
                );

        long totalIncidents =
                ((Number) counts.get("total_incidents")).longValue();

        long openIncidents =
                ((Number) counts.get("open_incidents")).longValue();

        long resolvedIncidents =
                ((Number) counts.get("resolved_incidents")).longValue();

        // LinkedHashMap allows avgAckMinutes to be null
        Map<String, Object> summary = new LinkedHashMap<>();

        // One report corresponds to one incident
        summary.put("totalReports", totalIncidents);
        summary.put("totalIncidents", totalIncidents);

        summary.put("openIncidents", openIncidents);
        summary.put("resolvedIncidents", resolvedIncidents);

        // Average acknowledgment time in minutes
        // Null if no assignments were acknowledged
        summary.put(
                "avgAckMinutes",
                analyticsRepository.getAverageAckMinutes(
                        range.from(),
                        range.to()
                )
        );

        // Incident breakdowns
        summary.put(
                "byType",
                analyticsRepository.getIncidentsByType(
                        range.from(),
                        range.to()
                )
        );

        summary.put(
                "bySeverity",
                analyticsRepository.getIncidentsBySeverity(
                        range.from(),
                        range.to()
                )
        );

        return summary;
    }

    // 2. Get workload statistics for all responders
    public List<Map<String, Object>> getResponderWorkload(
            OffsetDateTime from,
            OffsetDateTime to) {

        DateRange range = normalizeDateRange(from, to);

        return analyticsRepository.getResponderWorkload(
                range.from(),
                range.to()
        );
    }

    // 3. Apply default date range and validate supplied range
    private DateRange normalizeDateRange(
            OffsetDateTime from,
            OffsetDateTime to) {

        // Use current UTC time if "to" was not provided
        OffsetDateTime end = (to == null)
                ? OffsetDateTime.now(ZoneOffset.UTC)
                : to;

        // Default to seven days before the end date
        OffsetDateTime start = (from == null)
                ? end.minusDays(7)
                : from;

        // Invalid date ranges return HTTP 400
        if (!start.isBefore(end)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "'from' must be earlier than 'to'"
            );
        }

        return new DateRange(start, end);
    }

    // Holds the normalized date range
    private record DateRange(
            OffsetDateTime from,
            OffsetDateTime to
    ) {}
}
