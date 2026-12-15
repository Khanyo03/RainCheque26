package com.raincheque.controller;

import com.raincheque.RainChequeBackendApplication;
import com.raincheque.dto.TicketScanResponse;
import com.raincheque.dto.TicketScanResult;
import com.raincheque.entity.Booking;
import com.raincheque.entity.Event;
import com.raincheque.entity.EventAdminAssignment;
import com.raincheque.entity.Ticket;
import com.raincheque.entity.TicketStatus;
import com.raincheque.entity.TicketTier;
import com.raincheque.entity.User;
import com.raincheque.payment.repository.PaymentRepository;
import com.raincheque.repository.BookingRepository;
import com.raincheque.repository.EventAdminAssignmentRepository;
import com.raincheque.repository.EventRepository;
import com.raincheque.repository.TicketRepository;
import com.raincheque.repository.TicketTierRepository;
import com.raincheque.repository.UserRepository;
import com.raincheque.repository.VenueRepository;
import com.raincheque.service.QrCodeService;
import com.raincheque.service.TicketCheckInService;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Several scanners submit the same ticket at the same moment: exactly one check-in succeeds, the
 * rest get ALREADY_CHECKED_IN, and the ticket row records a single admin.
 */
@SpringBootTest(classes = RainChequeBackendApplication.class, properties = {
    "management.health.mail.enabled=false"
})
class TicketCheckInConcurrencyIntegrationTest {

    private static final int SCANNERS = 8;

    @MockitoBean
    private JavaMailSender javaMailSender;

    @Autowired private TicketCheckInService checkInService;
    @Autowired private EventAdminAssignmentRepository assignmentRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private VenueRepository venueRepository;
    @Autowired private EventRepository eventRepository;
    @Autowired private TicketTierRepository tierRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private TicketRepository ticketRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private QrCodeService qrCodeService;
    @Autowired private JdbcTemplate jdbcTemplate;

    @RepeatedTest(3)
    void concurrentScans_exactlyOneCheckIn() throws Exception {
        TicketScanFixtures fx = new TicketScanFixtures(userRepository, venueRepository, eventRepository,
                tierRepository, bookingRepository, ticketRepository, paymentRepository, passwordEncoder,
                qrCodeService, jdbcTemplate);
        User admin = fx.user("race-admin@test.local", User.Role.ADMIN, "Race Admin");
        User customer = fx.user("race-customer@test.local", User.Role.USER, "Race Customer");
        List<User> scanners = new ArrayList<>();
        for (int i = 0; i < SCANNERS; i++) {
            scanners.add(fx.user("race-door-" + i + "@test.local", User.Role.VENUE_ADMIN, "Door " + i));
        }

        Event event = fx.event("Race Event");
        TicketTier tier = fx.tier(event, "General");
        for (User scanner : scanners) {
            assignmentRepository.save(new EventAdminAssignment(event, scanner, admin.getId(), Instant.now()));
        }
        Ticket ticket = fx.ticket(fx.booking(customer, event, tier, Booking.BookingStatus.CONFIRMED),
                tier, TicketStatus.ACTIVE);
        String payload = fx.qrPayload(ticket);

        ExecutorService pool = Executors.newFixedThreadPool(SCANNERS);
        CountDownLatch ready = new CountDownLatch(SCANNERS);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<TicketScanResponse>> futures = new ArrayList<>();
        try {
            for (User scanner : scanners) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return checkInService.scan(scanner, event.getId(), payload);
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            List<TicketScanResult> results = new ArrayList<>();
            for (Future<TicketScanResponse> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS).result());
            }

            assertThat(results).filteredOn(r -> r == TicketScanResult.VALID_CHECKED_IN).hasSize(1);
            assertThat(results).filteredOn(r -> r == TicketScanResult.ALREADY_CHECKED_IN).hasSize(SCANNERS - 1);
        } finally {
            pool.shutdownNow();
        }

        Map<String, Object> row = fx.checkInRow(ticket);
        assertThat(row.get("STATUS")).isEqualTo("USED");
        long validatedBy = ((Number) row.get("VALIDATED_BY")).longValue();
        assertThat(scanners).extracting(User::getId).contains(validatedBy);

        // A retry after the race changes nothing.
        TicketScanResponse retry = checkInService.scan(scanners.get(0), event.getId(), payload);
        assertThat(retry.result()).isEqualTo(TicketScanResult.ALREADY_CHECKED_IN);
        assertThat(((Number) fx.checkInRow(ticket).get("VALIDATED_BY")).longValue()).isEqualTo(validatedBy);
    }
}
