package com.artonad.backend.resource;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class ResourceVerificationRequest {

    @NotBlank(message = "Verification status is required")
    @Pattern(
        regexp = "VERIFIED|REJECTED",
        message = "Status must be VERIFIED or REJECTED"
    )
    private String status;

    @NotBlank(message = "Verification reason is required")
    @Size(max = 1000, message = "Reason cannot exceed 1000 characters")
    private String reason;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}