package com.raincheque.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of POST /api/v1/admin/events/{eventId}/admins. */
public record EventAdminAssignRequest(
        @NotBlank @Email @Size(max = 255) String email
) {
}
