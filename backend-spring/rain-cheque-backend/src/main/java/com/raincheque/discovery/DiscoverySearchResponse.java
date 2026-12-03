package com.raincheque.discovery;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * @param limit     the effective (clamped) limit applied to the query
 * @param truncated true when {@code items.size() == limit}, meaning there may be more results
 */
@Schema(description = "Result of a discovery search")
public record DiscoverySearchResponse(
        @Schema(description = "Matching events") List<DiscoveryEventSummary> items,
        @Schema(description = "Number of items returned", example = "1") int count,
        @Schema(description = "Effective limit applied (after clamping to the maximum of 200)", example = "100") int limit,
        @Schema(description = "True when the result is full (count equals limit), so there may be more results",
                example = "false") boolean truncated) {
}
