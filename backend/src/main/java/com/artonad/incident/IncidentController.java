package com.artonad.incident;

import com.artonad.common.CurrentUser;
import com.artonad.incident.dto.CreateIncidentRequest;
import com.artonad.incident.dto.IncidentResponse;
import com.artonad.incident.dto.IncidentResponse.ResponderRef;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;

/**
 * Role rules also live in Dev2's SecurityConfig; here the services re-check them, and
 * ownership (a tourist reads only their own incident) is enforced in IncidentService.
 */
@RestController
@RequestMapping("/api/v1/incidents")
public class IncidentController {

    private final IncidentService service;

    public IncidentController(IncidentService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<IncidentResponse> create(@Valid @RequestBody CreateIncidentRequest request,
                                                   Authentication authentication) {
        IncidentResponse created = service.create(request, CurrentUser.from(authentication).userId());
        return ResponseEntity.created(URI.create("/api/v1/incidents/" + created.id())).body(created);
    }

    @GetMapping
    public List<IncidentResponse> list(Authentication authentication) {
        CurrentUser.from(authentication).requireStaff();
        return service.listAll();
    }

    @GetMapping("/{id}")
    public IncidentResponse get(@PathVariable long id, Authentication authentication) {
        CurrentUser user = CurrentUser.from(authentication);
        return service.getForUser(id, user.userId(), user.isStaff());
    }

    @GetMapping("/{id}/recommendations")
    public List<ResponderRef> recommendations(@PathVariable long id, Authentication authentication) {
        return service.recommendationsFor(id, CurrentUser.from(authentication));
    }
}