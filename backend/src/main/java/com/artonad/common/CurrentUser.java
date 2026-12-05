package com.artonad.common;

import org.springframework.security.core.Authentication;

/** The logged-in user as Dev2's JwtAuthenticationFilter describes it: principal = Long user id. */
public record CurrentUser(long userId, String role) {

    public static CurrentUser from(Authentication authentication) {
        long userId = (Long) authentication.getPrincipal();
        String role = authentication.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .findFirst()
                .orElseThrow(() -> DomainException.forbidden("No role on this account"));
        return new CurrentUser(userId, role);
    }

    public boolean isAdmin()     { return "ADMIN".equals(role); }
    public boolean isStaff()     { return "ADMIN".equals(role) || "COORDINATOR".equals(role); }
    public boolean isResponder() { return "RESPONDER".equals(role); }

    public void requireAdmin() {
        if (!isAdmin()) throw DomainException.forbidden("Only an admin can do this");
    }

    public void requireStaff() {
        if (!isStaff()) throw DomainException.forbidden("Only an admin or coordinator can do this");
    }

    public void requireResponder() {
        if (!isResponder()) throw DomainException.forbidden("Only a responder can do this");
    }
}