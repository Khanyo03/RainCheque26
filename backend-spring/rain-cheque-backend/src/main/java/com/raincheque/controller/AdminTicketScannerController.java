package com.raincheque.controller;

import com.raincheque.dto.AttendanceSummaryResponse;
import com.raincheque.dto.CheckInRecordResponse;
import com.raincheque.dto.ScannerEventResponse;
import com.raincheque.dto.TicketScanRequest;
import com.raincheque.dto.TicketScanResponse;
import com.raincheque.entity.User;
import com.raincheque.service.TicketCheckInService;
import com.raincheque.service.TicketScannerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Admin ticket scanner API. Route security (SecurityConfig) allows only VENUE_ADMIN and ADMIN;
 * {@link TicketScannerService} then checks access to the specific event on every request.
 */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminTicketScannerController {

    static final int MAX_PAGE_SIZE = 100;

    private final TicketScannerService scannerService;
    private final TicketCheckInService checkInService;

    /** Events the current admin may scan tickets for. */
    @GetMapping("/scanner/events")
    public ResponseEntity<Page<ScannerEventResponse>> listScannableEvents(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal User admin) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
        return ResponseEntity.ok(scannerService.listScannableEvents(admin, pageable));
    }

    /** Scanner details for one event. 403 unless the admin may manage the event. */
    @GetMapping("/events/{eventId}/scanner")
    public ResponseEntity<ScannerEventResponse> getScannerEvent(
            @PathVariable Long eventId,
            @AuthenticationPrincipal User admin) {
        return ResponseEntity.ok(scannerService.getScannerEvent(admin, eventId));
    }

    /** Attendance counts for the event. 403 unless the admin may manage the event. */
    @GetMapping("/events/{eventId}/scanner/summary")
    public ResponseEntity<AttendanceSummaryResponse> getAttendanceSummary(
            @PathVariable Long eventId,
            @AuthenticationPrincipal User admin) {
        return ResponseEntity.ok(scannerService.getAttendanceSummary(admin, eventId));
    }

    /** Recent check-ins, newest first. 403 unless the admin may manage the event. */
    @GetMapping("/events/{eventId}/check-ins")
    public ResponseEntity<Page<CheckInRecordResponse>> listCheckIns(
            @PathVariable Long eventId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal User admin) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
        return ResponseEntity.ok(scannerService.listCheckIns(admin, eventId, pageable));
    }

    /**
     * Validate a scanned QR code and check the ticket in. Every scan outcome (accepted or rejected)
     * is HTTP 200 with a result code; 403 if the admin may not manage the event.
     */
    @PostMapping("/events/{eventId}/tickets/scan")
    public ResponseEntity<TicketScanResponse> scanTicket(
            @PathVariable Long eventId,
            @Valid @RequestBody TicketScanRequest request,
            @AuthenticationPrincipal User admin) {
        return ResponseEntity.ok(checkInService.scan(admin, eventId, request.qrPayload()));
    }
}
