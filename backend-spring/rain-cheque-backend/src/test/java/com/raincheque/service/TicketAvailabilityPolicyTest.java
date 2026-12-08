package com.raincheque.service;

import com.raincheque.service.TicketAvailabilityPolicy.Availability;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Privacy review F-3: public tier availability status. */
class TicketAvailabilityPolicyTest {

    private final TicketAvailabilityPolicy defaults = new TicketAvailabilityPolicy(10, 5);

    @ParameterizedTest(name = "remaining={0}, total={1} -> {2}")
    @CsvSource({
            "0,    100,  SOLD_OUT",
            "-1,   100,  SOLD_OUT",
            "1,    100,  FEW_LEFT",
            "5,    100,  FEW_LEFT",
            "10,   100,  FEW_LEFT",   // 10% of 100
            "11,   100,  AVAILABLE",
            "5,    10,   FEW_LEFT",   // min 5 beats 10% of 10
            "6,    10,   AVAILABLE",
            "100,  1000, FEW_LEFT",
            "101,  1000, AVAILABLE",
            "6,    55,   AVAILABLE",  // 10% of 55 = 5.5
            "500,  500,  AVAILABLE"
    })
    void table(int remaining, int total, Availability expected) {
        assertThat(defaults.classify(remaining, total)).isEqualTo(expected);
    }

    @Test
    void nullsAreSoldOut() {
        assertThat(defaults.classify(null, null)).isEqualTo(Availability.SOLD_OUT);
    }

    @Test
    void rejectsInvalidConfig() {
        assertThatThrownBy(() -> new TicketAvailabilityPolicy(101, 5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TicketAvailabilityPolicy(10, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Property: classification equals the spec formula for any config and counts.
     * SOLD_OUT iff remaining <= 0; FEW_LEFT iff 0 < remaining <= max(min, percent% of total).
     * <b>Validates: privacy review F-3 thresholds</b>
     */
    @Property(tries = 500)
    void matchesThresholdFormula(@ForAll @IntRange(min = -5, max = 20_000) int remaining,
                                 @ForAll @IntRange(min = 0, max = 20_000) int total,
                                 @ForAll @IntRange(min = 0, max = 100) int percent,
                                 @ForAll @IntRange(min = 0, max = 50) int min) {
        Availability actual = new TicketAvailabilityPolicy(percent, min).classify(remaining, total);
        double threshold = Math.max(min, total * percent / 100.0);
        Availability expected = remaining <= 0 ? Availability.SOLD_OUT
                : remaining <= threshold ? Availability.FEW_LEFT
                : Availability.AVAILABLE;
        assertThat(actual).isEqualTo(expected);
    }
}
