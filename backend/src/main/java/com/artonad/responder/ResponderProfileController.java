package com.artonad.responder;

import com.artonad.common.CurrentUser;
import com.artonad.incident.dto.LocationDto;
import com.artonad.responder.dto.AvailabilityRequest;
import com.artonad.responder.dto.CreateResponderRequest;
import com.artonad.responder.dto.ResponderProfile;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

/** Dev2's ResponderController keeps GET /api/v1/responders; everything else here is Dev1's. */
@RestController
@RequestMapping("/api/v1/responders")
public class ResponderProfileController {

    private final ResponderProfileService service;

    public ResponderProfileController(ResponderProfileService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ResponderProfile> create(@Valid @RequestBody CreateResponderRequest request,
                                                   Authentication authentication) {
        ResponderProfile created = service.create(request, CurrentUser.from(authentication));
        return ResponseEntity.created(URI.create("/api/v1/responders/" + created.id())).body(created);
    }

    @GetMapping("/me")
    public ResponderProfile me(Authentication authentication) {
        return service.getOwn(CurrentUser.from(authentication));
    }

    @GetMapping("/{id}")
    public ResponderProfile get(@PathVariable long id, Authentication authentication) {
        return service.getForUser(id, CurrentUser.from(authentication));
    }

    @PatchMapping("/me/availability")
    public ResponderProfile setAvailability(@Valid @RequestBody AvailabilityRequest request,
                                            Authentication authentication) {
        return service.setAvailability(CurrentUser.from(authentication), request.available());
    }

    @PatchMapping("/me/location")
    public ResponderProfile setLocation(@Valid @RequestBody LocationDto location, Authentication authentication) {
        return service.setLocation(CurrentUser.from(authentication), location);
    }
}