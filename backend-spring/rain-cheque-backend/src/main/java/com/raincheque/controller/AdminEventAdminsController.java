package com.raincheque.controller;

import com.raincheque.dto.EventAdminAssignRequest;
import com.raincheque.dto.EventAdminResponse;
import com.raincheque.entity.User;
import com.raincheque.service.EventAdminAssignmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Manage which admins may scan tickets for an event. ADMIN only (enforced in SecurityConfig).
 */
@RestController
@RequestMapping("/api/v1/admin/events/{eventId}/admins")
@RequiredArgsConstructor
public class AdminEventAdminsController {

    private final EventAdminAssignmentService assignmentService;

    @GetMapping
    public ResponseEntity<List<EventAdminResponse>> listAdmins(@PathVariable Long eventId) {
        return ResponseEntity.ok(assignmentService.listAdmins(eventId));
    }

    /** Assign a VENUE_ADMIN or ADMIN user by email. Idempotent. */
    @PostMapping
    public ResponseEntity<EventAdminResponse> assignAdmin(
            @PathVariable Long eventId,
            @Valid @RequestBody EventAdminAssignRequest request,
            @AuthenticationPrincipal User actingAdmin) {
        return ResponseEntity.ok(assignmentService.assign(eventId, request.email(), actingAdmin));
    }

    /** Remove an assignment. Idempotent; returns 204 even if the user was not assigned. */
    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> unassignAdmin(
            @PathVariable Long eventId,
            @PathVariable Long userId,
            @AuthenticationPrincipal User actingAdmin) {
        assignmentService.unassign(eventId, userId, actingAdmin);
        return ResponseEntity.noContent().build();
    }
}
