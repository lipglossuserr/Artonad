
package com.artonad.backend.analytics;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    // GET /api/v1/analytics/summary?from=...&to=...
    @GetMapping("/summary")
    public Map<String, Object> getSummary(
            @RequestParam(required = false) OffsetDateTime from,
            @RequestParam(required = false) OffsetDateTime to) {

        return analyticsService.getSummary(from, to);
    }

    // GET /api/v1/analytics/responder-workload?from=...&to=...
    @GetMapping("/responder-workload")
    public List<Map<String, Object>> getResponderWorkload(
            @RequestParam(required = false) OffsetDateTime from,
            @RequestParam(required = false) OffsetDateTime to) {

        return analyticsService.getResponderWorkload(from, to);
    }
}
