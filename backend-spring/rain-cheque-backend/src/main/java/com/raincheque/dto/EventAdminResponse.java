package com.raincheque.dto;

import com.raincheque.entity.EventAdminAssignment;
import com.raincheque.entity.User;

import java.time.Instant;

/** An admin assigned to an event. Returned only to ADMIN users. */
public record EventAdminResponse(
        Long userId,
        String email,
        String fullName,
        String role,
        Instant assignedAt
) {
    public static EventAdminResponse from(EventAdminAssignment assignment) {
        User user = assignment.getUser();
        return new EventAdminResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRole() != null ? user.getRole().name() : null,
                assignment.getAssignedAt());
    }
}
