package com.artonad.backend.timeline;

import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/incidents")
public class TimelineController {

    private final TimelineService service;

    public TimelineController(TimelineService service) {
        this.service = service;
    }

    @GetMapping("/{id}/timeline")
    public List<AuditEventResponse> getTimeline(
            @PathVariable Long id) {

        return service.getTimeline(id);
    }
}