package com.artonad.assignment;

import com.artonad.assignment.dto.AssignmentView;
import com.artonad.assignment.dto.DispatchRequest;
import com.artonad.common.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class AssignmentController {

    private final AssignmentService service;

    public AssignmentController(AssignmentService service) {
        this.service = service;
    }

    @PostMapping("/incidents/{incidentId}/assignments")
    public ResponseEntity<AssignmentView> dispatch(@PathVariable long incidentId,
                                                   @Valid @RequestBody DispatchRequest request,
                                                   Authentication authentication) {
        AssignmentView created = service.dispatch(incidentId, request.responderId(), CurrentUser.from(authentication));
        return ResponseEntity.created(URI.create("/api/v1/assignments/" + created.id())).body(created);
    }

    @GetMapping("/incidents/{incidentId}/assignments")
    public List<AssignmentView> history(@PathVariable long incidentId, Authentication authentication) {
        return service.historyFor(incidentId, CurrentUser.from(authentication));
    }

    @GetMapping("/assignments/{id}")
    public AssignmentView get(@PathVariable long id, Authentication authentication) {
        return service.getForUser(id, CurrentUser.from(authentication));
    }
}