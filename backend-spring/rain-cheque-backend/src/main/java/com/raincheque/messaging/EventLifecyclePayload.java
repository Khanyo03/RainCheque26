package com.raincheque.messaging;

import java.math.BigDecimal;
import java.time.Instant;

/** Public-only event fields carried on the lifecycle topic. */
public record EventLifecyclePayload(
        Long id,
        String title,
        String category,
        String venueName,
        String address,
        Double latitude,
        Double longitude,
        Instant startDate,
        Instant endDate,
        BigDecimal ticketPrice,
        String status) {
}
