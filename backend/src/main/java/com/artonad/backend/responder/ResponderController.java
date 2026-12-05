package com.artonad.backend.responder;

import com.artonad.responder.ResponderProfileService;
import com.artonad.responder.dto.ResponderListItem;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/responders")
public class ResponderController {

    private final ResponderProfileService profileService;

    public ResponderController(ResponderProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping
    public List<ResponderListItem> getResponders() {
        return profileService.listAll();
    }
}
