package com.raincheque.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.raincheque.dto.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory, per-IP, fixed-window (1 minute) rate limiter.
 *
 * <ul>
 *   <li>{@code /api/v1/auth/**}: 10 requests per minute (fixed).</li>
 *   <li>{@code /api/v1/discovery/**}: {@code raincheque.ratelimit.discovery.requests-per-minute}
 *       (default 60), switchable with {@code raincheque.ratelimit.discovery.enabled} (default true).</li>
 * </ul>
 *
 * <p>The client is identified by {@link HttpServletRequest#getRemoteAddr()} only. Behind a reverse
 * proxy (Render), set {@code server.forward-headers-strategy=native} so Tomcat's RemoteIpValve
 * replaces the remote address with the client IP from {@code X-Forwarded-For}, but only when the
 * request comes from a trusted internal proxy address. Reading {@code X-Forwarded-For} directly would
 * let any client pick its own rate-limit key.
 *
 * <p>Each bucket's map holds at most {@value #MAX_TRACKED_CLIENTS} IPs. When full, expired windows
 * are purged; if it is still full, new IPs pass unlimited (fail open) until entries expire, so rotating
 * IPs cannot exhaust memory or lock out real users.
 *
 * <p>State is per instance. For several instances, replace with a shared store (e.g. Redis).
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    static final int AUTH_MAX_REQUESTS_PER_MINUTE = 10;
    static final long WINDOW_MS = 60_000;
    static final int MAX_TRACKED_CLIENTS = 10_000;

    private static final String AUTH_PREFIX = "/api/v1/auth/";
    private static final String DISCOVERY_PREFIX = "/api/v1/discovery/";

    private final Clock clock;
    private final boolean discoveryEnabled;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final FixedWindowLimiter authLimiter;
    private final FixedWindowLimiter discoveryLimiter;

    @Autowired
    public RateLimitFilter(
            @Value("${raincheque.ratelimit.discovery.enabled:true}") boolean discoveryEnabled,
            @Value("${raincheque.ratelimit.discovery.requests-per-minute:60}") int discoveryRequestsPerMinute) {
        this(Clock.systemUTC(), discoveryEnabled, discoveryRequestsPerMinute, MAX_TRACKED_CLIENTS);
    }

    RateLimitFilter(Clock clock, boolean discoveryEnabled, int discoveryRequestsPerMinute, int maxTrackedClients) {
        if (discoveryRequestsPerMinute < 1) {
            throw new IllegalStateException("raincheque.ratelimit.discovery.requests-per-minute must be at least 1");
        }
        this.clock = clock;
        this.discoveryEnabled = discoveryEnabled;
        this.authLimiter = new FixedWindowLimiter(AUTH_MAX_REQUESTS_PER_MINUTE, maxTrackedClients);
        this.discoveryLimiter = new FixedWindowLimiter(discoveryRequestsPerMinute, maxTrackedClients);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        String clientIp = request.getRemoteAddr();

        if (path.startsWith(AUTH_PREFIX)) {
            Decision d = authLimiter.tryAcquire(clientIp, clock.millis());
            if (!d.allowed()) {
                response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                response.setHeader("Retry-After", String.valueOf(d.retryAfterSeconds()));
                response.setContentType("application/json");
                response.getWriter().write(
                    "{\"timestamp\":\"" + clock.instant() + "\",\"status\":429,\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded. Try again in 1 minute.\"}"
                );
                return;
            }
        } else if (discoveryEnabled && path.startsWith(DISCOVERY_PREFIX)) {
            Decision d = discoveryLimiter.tryAcquire(clientIp, clock.millis());
            response.setHeader("X-RateLimit-Limit", String.valueOf(discoveryLimiter.limit));
            response.setHeader("X-RateLimit-Remaining", String.valueOf(d.remaining()));
            if (!d.allowed()) {
                response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                response.setHeader("Retry-After", String.valueOf(d.retryAfterSeconds()));
                response.setContentType("application/json");
                ErrorResponse body = new ErrorResponse(clock.instant().toString(), 429, "Too Many Requests",
                        "Too many requests. Please try again shortly.", null);
                response.getWriter().write(objectMapper.writeValueAsString(body));
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    /** Number of IPs currently tracked by the discovery limiter (for tests). */
    int discoveryTrackedClients() {
        return discoveryLimiter.windows.size();
    }

    record Decision(boolean allowed, int remaining, long retryAfterSeconds) { }

    /** Fixed one-minute window per key, with a cap on tracked keys. */
    static final class FixedWindowLimiter {
        private final int limit;
        private final int maxKeys;
        final Map<String, Window> windows = new ConcurrentHashMap<>();

        FixedWindowLimiter(int limit, int maxKeys) {
            this.limit = limit;
            this.maxKeys = maxKeys;
        }

        Decision tryAcquire(String key, long now) {
            if (!windows.containsKey(key) && windows.size() >= maxKeys) {
                windows.values().removeIf(w -> now - w.start >= WINDOW_MS);
                if (windows.size() >= maxKeys) {
                    log.warn("Rate limiter is tracking {} clients; letting new client through untracked", maxKeys);
                    return new Decision(true, limit, 0);
                }
            }
            Window w = windows.compute(key, (k, existing) ->
                    existing == null || now - existing.start >= WINDOW_MS
                            ? new Window(now, 1) : new Window(existing.start, existing.count + 1));
            if (w.count > limit) {
                long retryMs = w.start + WINDOW_MS - now;
                return new Decision(false, 0, Math.max(1, (retryMs + 999) / 1000));
            }
            return new Decision(true, limit - w.count, 0);
        }
    }

    record Window(long start, int count) { }
}
