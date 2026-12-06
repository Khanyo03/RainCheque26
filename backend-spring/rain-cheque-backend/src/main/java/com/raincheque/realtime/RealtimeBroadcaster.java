package com.raincheque.realtime;

/** Sends a discovery update to connected clients. Best-effort: implementations may drop messages. */
public interface RealtimeBroadcaster {

    void broadcast(DiscoveryEventUpdate update);
}
