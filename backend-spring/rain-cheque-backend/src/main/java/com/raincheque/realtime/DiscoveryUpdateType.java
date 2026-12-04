package com.raincheque.realtime;

import com.raincheque.messaging.EventLifecycleType;

/**
 * Wire-level update type. Clients only need "show or replace this marker" or "remove it",
 * so the three lifecycle types are collapsed into two.
 */
public enum DiscoveryUpdateType {
    /** Event is (still) public: add the marker or replace the one with the same id. */
    EVENT_UPSERTED,
    /** Event is no longer public: remove the marker. */
    EVENT_REMOVED;

    /**
     * Maps a lifecycle message to a wire type. PUBLISHED and UPDATED become UPSERTED only when the
     * payload status is PUBLISHED; CANCELLED, or any other status (DRAFT, COMPLETED, unknown, null),
     * becomes REMOVED so a non-public event is never shown.
     *
     * @param lifecycleType lifecycle message type; null is treated as REMOVED
     * @param payloadStatus status in the lifecycle payload; null is treated as not published
     */
    public static DiscoveryUpdateType from(EventLifecycleType lifecycleType, String payloadStatus) {
        if (lifecycleType == null || lifecycleType == EventLifecycleType.EVENT_CANCELLED) {
            return EVENT_REMOVED;
        }
        return "PUBLISHED".equals(payloadStatus) ? EVENT_UPSERTED : EVENT_REMOVED;
    }
}
