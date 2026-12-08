package com.raincheque.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Browser origins allowed by the REST CORS filter ({@code app.cors.allowed-origins}, env
 * {@code APP_CORS_ALLOWED_ORIGINS}). Validated at startup:
 * <ul>
 *   <li>Each entry must be exactly {@code http(s)://host[:port]}: no {@code *}, no path, query or
 *       trailing slash. Browsers send Origin in that form, so anything else never matches.</li>
 *   <li>Values are trimmed; blank entries are dropped.</li>
 *   <li>An empty list is allowed outside the {@code prod} profile (no cross-origin access, used by
 *       some tests). In {@code prod} an empty list stops startup.</li>
 *   <li>In {@code prod}, an {@code http://} origin that is not localhost logs a WARN rather than
 *       failing, so an http staging frontend still works.</li>
 * </ul>
 */
@Validated
@ConfigurationProperties(prefix = "app.cors")
public class CorsProperties implements EnvironmentAware, InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(CorsProperties.class);

    /** scheme://host[:port], host is a DNS name, IPv4 or bracketed IPv6. */
    private static final Pattern ORIGIN = Pattern.compile(
            "https?://([A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*"
                    + "|\\[[0-9A-Fa-f:.]+\\])(:[0-9]{1,5})?");

    private List<String> allowedOrigins = new ArrayList<>();
    private Environment environment;

    public List<String> getAllowedOrigins() {
        return allowedOrigins;
    }

    public void setAllowedOrigins(List<String> allowedOrigins) {
        this.allowedOrigins = normalize(allowedOrigins, "app.cors.allowed-origins");
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        if (environment == null || !environment.acceptsProfiles(Profiles.of("prod"))) {
            return;
        }
        if (allowedOrigins.isEmpty()) {
            throw new IllegalStateException(
                    "app.cors.allowed-origins (APP_CORS_ALLOWED_ORIGINS) must not be empty in the prod profile");
        }
        for (String origin : allowedOrigins) {
            if (origin.startsWith("http://") && !isLocalhost(origin)) {
                log.warn("app.cors.allowed-origins entry '{}' uses http:// in the prod profile; use https://", origin);
            }
        }
    }

    /**
     * Trims entries, splits any comma-separated values, drops blanks and rejects malformed origins.
     * Shared with the realtime origin list so both are checked the same way.
     */
    public static List<String> normalize(List<String> raw, String propertyName) {
        List<String> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        for (String value : raw) {
            if (value == null) {
                continue;
            }
            for (String part : value.split(",")) {
                String origin = part.trim();
                if (origin.isEmpty()) {
                    continue;
                }
                String problem = problem(origin);
                if (problem != null) {
                    throw new IllegalArgumentException(propertyName + " entry '" + origin + "' is invalid: "
                            + problem + ". Use the exact origin, e.g. https://app.example.com");
                }
                if (!result.contains(origin)) {
                    result.add(origin);
                }
            }
        }
        return result;
    }

    static String problem(String origin) {
        if (origin.contains("*")) {
            return "wildcards are not allowed";
        }
        if (!origin.startsWith("http://") && !origin.startsWith("https://")) {
            return "scheme must be http or https";
        }
        if (origin.endsWith("/")) {
            return "trailing slash (browsers send the Origin without one)";
        }
        String rest = origin.substring(origin.indexOf("://") + 3);
        if (rest.contains("/") || rest.contains("?") || rest.contains("#")) {
            return "must not contain a path, query or fragment";
        }
        if (!ORIGIN.matcher(origin).matches()) {
            return "must be scheme://host[:port]";
        }
        return null;
    }

    private static boolean isLocalhost(String origin) {
        String host = origin.substring(origin.indexOf("://") + 3).replaceFirst(":[0-9]+$", "");
        return Arrays.asList("localhost", "127.0.0.1", "[::1]").contains(host);
    }
}
