package com.raincheque.location;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Thrown by {@link LocationQueryValidator} when a nearby or bounds query has one or more invalid
 * parameters. Carries every violation found, each naming the request field, so the REST layer can
 * return all of them in one 400 response (mapped in {@code GlobalExceptionHandler} by Phase 3).
 */
public class InvalidLocationQueryException extends RuntimeException {

    /** A single invalid parameter: the request field name and a human-readable reason. */
    public record Violation(String field, String reason) {
    }

    private final List<Violation> violations;

    public InvalidLocationQueryException(List<Violation> violations) {
        super(describe(violations));
        if (violations == null || violations.isEmpty()) {
            throw new IllegalArgumentException("at least one violation is required");
        }
        this.violations = List.copyOf(violations);
    }

    public List<Violation> getViolations() {
        return violations;
    }

    private static String describe(List<Violation> violations) {
        if (violations == null) {
            return "Invalid location query";
        }
        return "Invalid location query: " + violations.stream()
                .map(v -> v.field() + " " + v.reason())
                .collect(Collectors.joining("; "));
    }
}
