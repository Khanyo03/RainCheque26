package com.raincheque.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Maps exact tier stock to a coarse public availability status, so public responses
 * do not reveal sales volume (privacy review F-3).
 * <p>
 * SOLD_OUT when remaining &lt;= 0; FEW_LEFT when remaining &lt;= max(minFew, percent% of total);
 * otherwise AVAILABLE.
 */
@Component
public class TicketAvailabilityPolicy {

    public enum Availability { AVAILABLE, FEW_LEFT, SOLD_OUT }

    private final int thresholdPercent;
    private final int fewLeftMin;

    public TicketAvailabilityPolicy(
            @Value("${raincheque.events.few-left-threshold-percent:10}") int thresholdPercent,
            @Value("${raincheque.events.few-left-min:5}") int fewLeftMin) {
        if (thresholdPercent < 0 || thresholdPercent > 100) {
            throw new IllegalArgumentException("raincheque.events.few-left-threshold-percent must be 0-100");
        }
        if (fewLeftMin < 0) {
            throw new IllegalArgumentException("raincheque.events.few-left-min must be >= 0");
        }
        this.thresholdPercent = thresholdPercent;
        this.fewLeftMin = fewLeftMin;
    }

    public Availability classify(Integer remaining, Integer total) {
        int r = remaining == null ? 0 : remaining;
        int t = total == null ? 0 : Math.max(total, 0);
        if (r <= 0) {
            return Availability.SOLD_OUT;
        }
        // Integer arithmetic on longs avoids overflow; 10% of 55 = 5.5 -> compare r*100 <= 55*10.
        long r100 = (long) r * 100;
        boolean belowPercent = r100 <= (long) t * thresholdPercent;
        if (r <= fewLeftMin || belowPercent) {
            return Availability.FEW_LEFT;
        }
        return Availability.AVAILABLE;
    }
}
