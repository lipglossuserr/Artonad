package com.artonad.assignment;

import com.artonad.assignment.dto.AssignmentView;
import com.artonad.assignment.dto.CancelRequest;
import com.artonad.assignment.dto.ReassignRequest;
import com.artonad.common.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

/** Staff-only changes to a running assignment. The responder's own endpoints are in ResponderAssignmentController. */
@RestController
@RequestMapping("/api/v1/assignments")
public class StaffAssignmentController {

    private final StaffAssignmentService service;

    public StaffAssignmentController(StaffAssignmentService service) {
        this.service = service;
    }

    /** 200 with the cancelled assignment. */
    @PostMapping("/{id}/cancel")
    public AssignmentView cancel(@PathVariable long id,
                                 @Valid @RequestBody CancelRequest request,
                                 Authentication authentication) {
        return service.cancel(id, request.reason(), CurrentUser.from(authentication));
    }

    /** 201 with the NEW assignment; the old one is CANCELLED in the same transaction. */
    @PostMapping("/{id}/reassign")
    public ResponseEntity<AssignmentView> reassign(@PathVariable long id,
                                                   @Valid @RequestBody ReassignRequest request,
                                                   Authentication authentication) {
        AssignmentView created = service.reassign(id, request.responderId(), request.reason(),
                CurrentUser.from(authentication));
        return ResponseEntity.created(URI.create("/api/v1/assignments/" + created.id())).body(created);
    }
}