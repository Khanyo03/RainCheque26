package com.raincheque.realtime;

import lombok.extern.slf4j.Slf4j;

/**
 * Fallback broadcaster used when realtime is disabled: it only logs at DEBUG. Registered by
 * {@link RealtimeBroadcasterConfig}, not by component scanning.
 */
@Slf4j
public class LoggingRealtimeBroadcaster implements RealtimeBroadcaster {

    @Override
    public void broadcast(DiscoveryEventUpdate update) {
        log.debug("Realtime update (not sent, realtime disabled): {} event {} version {}",
                update.type(), update.eventId(), update.version());
    }
}
