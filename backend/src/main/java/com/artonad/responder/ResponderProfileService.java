package com.artonad.responder;

import com.artonad.common.CurrentUser;
import com.artonad.common.DomainException;
import com.artonad.incident.dto.LocationDto;
import com.artonad.responder.ResponderProfileRepository.AccountRow;
import com.artonad.responder.dto.CreateResponderRequest;
import com.artonad.responder.dto.ResponderListItem;
import com.artonad.responder.dto.ResponderProfile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class ResponderProfileService {

    private final ResponderProfileRepository repository;

    public ResponderProfileService(ResponderProfileRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public ResponderProfile create(CreateResponderRequest request, CurrentUser caller) {
        caller.requireAdmin();

        Set<String> codes = CapabilityCodes.validated(request.capabilityCodes());
        String role = CapabilityCodes.primaryRoleFor(codes);

        long userId = request.userId();
        AccountRow account = repository.findAccount(userId)
                .orElseThrow(() -> DomainException.invalid("userId does not match an account"));
        if (!"RESPONDER".equals(account.role())) {
            throw DomainException.invalid("The account must have the RESPONDER role");
        }
        if (repository.existsByUserId(userId)) {
            throw DomainException.conflict("This account already has a responder profile");
        }

        long id;
        try {
            id = repository.insertResponder(account.name(), role, userId,
                    blankToNull(request.teamName()), request.location().lat(), request.location().lng());
        } catch (DataIntegrityViolationException e) {       // two admins racing for the same account
            throw DomainException.conflict("This account already has a responder profile");
        }
        repository.insertCapabilities(id, codes);
        return toProfile(load(id));
    }

    @Transactional(readOnly = true)
    public ResponderProfile getOwn(CurrentUser caller) {
        caller.requireResponder();
        return toProfile(ownRow(caller));
    }

    @Transactional(readOnly = true)
    public ResponderProfile getForUser(long id, CurrentUser caller) {
        ResponderRow row = load(id);                         // a missing id is always 404, never 403
        boolean owner = caller.isResponder() && Objects.equals(row.userId(), caller.userId());
        if (!caller.isStaff() && !owner) {
            throw DomainException.forbidden("You can only view your own responder profile");
        }
        return toProfile(row);
    }

    @Transactional
    public ResponderProfile setAvailability(CurrentUser caller, boolean available) {
        caller.requireResponder();
        long responderId = ownRow(caller).id();

        repository.lockResponder(responderId);               // dispatch locks this row too
        if (repository.hasActiveAssignment(responderId)) {
            throw DomainException.conflict("You have an active assignment; finish it before changing availability");
        }
        repository.updateAvailability(responderId, available);
        return toProfile(load(responderId));
    }

    @Transactional
    public ResponderProfile setLocation(CurrentUser caller, LocationDto location) {
        caller.requireResponder();
        long responderId = ownRow(caller).id();
        repository.updateLocation(responderId, location.lat(), location.lng());
        return toProfile(load(responderId));
    }

    /** Shared query for staff screens and for Dev2's existing GET /responders. */
    @Transactional(readOnly = true)
    public List<ResponderListItem> listAll() {
        return repository.findAll().stream().map(this::toListItem).toList();
    }

    // ---------- helpers ----------

    private ResponderRow load(long id) {
        return repository.findById(id)
                .orElseThrow(() -> DomainException.notFound("Responder " + id + " not found"));
    }

    private ResponderRow ownRow(CurrentUser caller) {
        return repository.findByUserId(caller.userId())
                .orElseThrow(() -> DomainException.notFound("No responder profile is linked to this account"));
    }

    private ResponderProfile toProfile(ResponderRow row) {
        return new ResponderProfile(row.id(), row.userId(), row.name(), row.teamName(), row.capabilityCodes(),
                row.available(), row.status(), new LocationDto(row.lat(), row.lng()), row.locationUpdatedAt());
    }

    private ResponderListItem toListItem(ResponderRow row) {
        return new ResponderListItem(row.id(), row.name(), row.role(), row.available(),
                new LocationDto(row.lat(), row.lng()), row.userId(), row.capabilityCodes(),
                row.status(), row.locationUpdatedAt());
    }

    private static String blankToNull(String text) {
        return (text == null || text.isBlank()) ? null : text.trim();
    }
}