package com.raincheque.service;

import com.raincheque.dto.ScannerEventResponse;
import com.raincheque.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read operations for the admin ticket scanner. Every method checks event-level access through
 * {@link EventAdminAuthorisationService}.
 */
@Service
@RequiredArgsConstructor
public class TicketScannerService {

    private final EventAdminAuthorisationService authorisationService;

    /** Events the admin may scan tickets for. */
    @Transactional(readOnly = true)
    public Page<ScannerEventResponse> listScannableEvents(User admin, Pageable pageable) {
        return authorisationService.findManageableEvents(admin, pageable).map(ScannerEventResponse::from);
    }

    /** Scanner header details for one event. 403 if the admin may not manage it. */
    @Transactional(readOnly = true)
    public ScannerEventResponse getScannerEvent(User admin, Long eventId) {
        return ScannerEventResponse.from(authorisationService.requireManageableEvent(admin, eventId));
    }
}
