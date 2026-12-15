package com.raincheque.dto;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AttendanceSummaryResponseTest {

    private static final Instant NOW = Instant.parse("2026-12-20T18:00:00Z");

    @Test
    void totalIsCheckedInPlusRemaining() {
        AttendanceSummaryResponse r = AttendanceSummaryResponse.of(1L, 40, 60, NOW);
        assertThat(r.totalEligibleTickets()).isEqualTo(100);
        assertThat(r.checkInPercentage()).isEqualTo(40.0);
        assertThat(r.generatedAt()).isEqualTo(NOW);
    }

    @Test
    void percentageIsRoundedToOneDecimal() {
        assertThat(AttendanceSummaryResponse.of(1L, 1, 2, NOW).checkInPercentage()).isEqualTo(33.3);
        assertThat(AttendanceSummaryResponse.of(1L, 2, 1, NOW).checkInPercentage()).isEqualTo(66.7);
        assertThat(AttendanceSummaryResponse.of(1L, 1, 0, NOW).checkInPercentage()).isEqualTo(100.0);
    }

    @Test
    void noTicketsMeansZeroPercent() {
        AttendanceSummaryResponse r = AttendanceSummaryResponse.of(1L, 0, 0, NOW);
        assertThat(r.totalEligibleTickets()).isZero();
        assertThat(r.checkInPercentage()).isZero();
    }
}
