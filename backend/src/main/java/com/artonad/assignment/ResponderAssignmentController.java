package com.artonad.assignment;

import com.artonad.assignment.dto.AssignmentView;
import com.artonad.assignment.dto.DecisionRequest;
import com.artonad.assignment.dto.ProgressRequest;
import com.artonad.common.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * The responder's own endpoints. GET /assignments/{id} (staff or owner) stays in AssignmentController;
 * Spring prefers the literal /assignments/me over that pattern, so the two never clash.
 */
@RestController
@RequestMapping("/api/v1/assignments")
public class ResponderAssignmentController {

    private final ResponderAssignmentService service;

    public ResponderAssignmentController(ResponderAssignmentService service) {
        this.service = service;
    }

    @GetMapping("/me")
    public List<AssignmentView> mine(Authentication authentication) {
        return service.mine(CurrentUser.from(authentication));
    }

    @PostMapping("/{id}/decision")
    public AssignmentView decide(@PathVariable long id,
                                 @Valid @RequestBody DecisionRequest request,
                                 Authentication authentication) {
        return service.decide(id, request.decision(), CurrentUser.from(authentication));
    }

    @PatchMapping("/{id}/status")
    public AssignmentView updateProgress(@PathVariable long id,
                                         @Valid @RequestBody ProgressRequest request,
                                         Authentication authentication) {
        return service.updateProgress(id, request.status(), CurrentUser.from(authentication));
    }
}