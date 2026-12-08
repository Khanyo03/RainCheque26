package com.raincheque.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    /** Clock whose time the test moves by hand. */
    static final class MutableClock extends Clock {
        long millis = Instant.parse("2026-12-01T10:00:00Z").toEpochMilli();
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public long millis() { return millis; }
        @Override public Instant instant() { return Instant.ofEpochMilli(millis); }
    }

    private final MutableClock clock = new MutableClock();

    private static MockHttpServletResponse call(RateLimitFilter filter, String path, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRemoteAddr(ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void sixtyFirstDiscoveryRequestGets429WithRetryAfterAndErrorBody() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(clock, true, 60, 10_000);
        for (int i = 1; i <= 60; i++) {
            MockHttpServletResponse ok = call(filter, "/api/v1/discovery/events", "1.1.1.1");
            assertThat(ok.getStatus()).isEqualTo(200);
            assertThat(ok.getHeader("X-RateLimit-Limit")).isEqualTo("60");
            assertThat(ok.getHeader("X-RateLimit-Remaining")).isEqualTo(String.valueOf(60 - i));
        }
        clock.millis += 15_500;
        MockHttpServletResponse limited = call(filter, "/api/v1/discovery/events/nearby", "1.1.1.1");

        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader("Retry-After")).isEqualTo("45");
        assertThat(limited.getHeader("X-RateLimit-Remaining")).isEqualTo("0");
        assertThat(limited.getContentType()).startsWith("application/json");
        JsonNode body = new ObjectMapper().readTree(limited.getContentAsString());
        assertThat(body.get("status").asInt()).isEqualTo(429);
        assertThat(body.get("error").asText()).isEqualTo("Too Many Requests");
        assertThat(body.get("message").asText()).isEqualTo("Too many requests. Please try again shortly.");
        assertThat(Instant.parse(body.get("timestamp").asText())).isEqualTo(clock.instant());
        assertThat(body.has("fieldErrors")).isTrue();
    }

    @Test
    void otherIpsAreUnaffectedAndWindowResets() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(clock, true, 2, 10_000);
        call(filter, "/api/v1/discovery/events", "1.1.1.1");
        call(filter, "/api/v1/discovery/events", "1.1.1.1");
        assertThat(call(filter, "/api/v1/discovery/events", "1.1.1.1").getStatus()).isEqualTo(429);
        assertThat(call(filter, "/api/v1/discovery/events", "2.2.2.2").getStatus()).isEqualTo(200);

        clock.millis += 60_000;
        assertThat(call(filter, "/api/v1/discovery/events", "1.1.1.1").getStatus()).isEqualTo(200);
    }

    @Test
    void forwardedForHeaderIsNotTrusted() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(clock, true, 1, 10_000);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/discovery/events");
        request.setRemoteAddr("1.1.1.1");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        MockHttpServletRequest spoofed = new MockHttpServletRequest("GET", "/api/v1/discovery/events");
        spoofed.setRemoteAddr("1.1.1.1");
        spoofed.addHeader("X-Forwarded-For", "9.9.9.9");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(spoofed, response, new MockFilterChain());
        assertThat(response.getStatus()).isEqualTo(429);
    }

    @Test
    void authLimitIsStillTenPerMinuteAndIndependent() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(clock, true, 60, 10_000);
        for (int i = 0; i < 10; i++) {
            assertThat(call(filter, "/api/v1/auth/login", "1.1.1.1").getStatus()).isEqualTo(200);
        }
        MockHttpServletResponse limited = call(filter, "/api/v1/auth/login", "1.1.1.1");
        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getContentAsString()).contains("Rate limit exceeded. Try again in 1 minute.");
        assertThat(call(filter, "/api/v1/discovery/events", "1.1.1.1").getStatus()).isEqualTo(200);
    }

    @Test
    void nonDiscoveryRoutesAndDisabledFlagAreUnlimited() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(clock, true, 1, 10_000);
        for (int i = 0; i < 5; i++) {
            MockHttpServletResponse r = call(filter, "/api/v1/events", "1.1.1.1");
            assertThat(r.getStatus()).isEqualTo(200);
            assertThat(r.getHeader("X-RateLimit-Limit")).isNull();
        }
        RateLimitFilter disabled = new RateLimitFilter(clock, false, 1, 10_000);
        for (int i = 0; i < 5; i++) {
            assertThat(call(disabled, "/api/v1/discovery/events", "1.1.1.1").getStatus()).isEqualTo(200);
        }
    }

    @Test
    void trackedClientsAreCappedAndExpiredWindowsPurged() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(clock, true, 1, 3);
        for (int i = 0; i < 10; i++) {
            assertThat(call(filter, "/api/v1/discovery/events", "10.0.0." + i).getStatus()).isEqualTo(200);
        }
        assertThat(filter.discoveryTrackedClients()).isEqualTo(3);

        clock.millis += 60_000;
        call(filter, "/api/v1/discovery/events", "10.0.1.1");
        assertThat(filter.discoveryTrackedClients()).isEqualTo(1);
    }

    /**
     * Within one window an IP gets exactly {@code limit} allowed requests.
     * <b>Validates: Requirements NFR rate limiting (Phase 6)</b>
     */
    @Property(tries = 50)
    void exactlyLimitRequestsAllowedPerWindow(@ForAll @IntRange(min = 1, max = 30) int limit,
                                              @ForAll @IntRange(min = 0, max = 60) int extra) throws Exception {
        RateLimitFilter filter = new RateLimitFilter(new MutableClock(), true, limit, 100);
        int allowed = 0;
        for (int i = 0; i < limit + extra; i++) {
            if (call(filter, "/api/v1/discovery/events", "1.1.1.1").getStatus() == 200) {
                allowed++;
            }
        }
        assertThat(allowed).isEqualTo(limit);
    }
}
