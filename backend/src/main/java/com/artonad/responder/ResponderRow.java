package com.artonad.responder;

import java.time.Instant;
import java.util.List;

/** One responder as the database describes it. The API views are built from this. */
public record ResponderRow(
        long id,
        Long userId,
        String name,
        String role,
        String teamName,
        List<String> capabilityCodes,
        boolean preference,          // the responder's own on/off-duty switch
        boolean busy,                // has an active assignment
        double lat,
        double lng,
        Instant locationUpdatedAt) {

    public String status() {
        return busy ? "BUSY" : (preference ? "AVAILABLE" : "OFF_DUTY");
    }

    /** In API responses "available" means: switched on AND not busy. */
    public boolean available() {
        return "AVAILABLE".equals(status());
    }
}