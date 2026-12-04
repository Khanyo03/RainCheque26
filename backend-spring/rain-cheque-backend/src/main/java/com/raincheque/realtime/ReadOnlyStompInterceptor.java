package com.raincheque.realtime;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;

/**
 * Makes the public STOMP channel read-only. Clients may CONNECT, SUBSCRIBE to the one configured
 * topic (exact match), UNSUBSCRIBE and DISCONNECT, and send heartbeats. Everything else (SEND, ACK,
 * transactions, other destinations, wildcards) is rejected, which makes the server answer with an
 * ERROR frame and close the session.
 */
public class ReadOnlyStompInterceptor implements ChannelInterceptor {

    private final String topic;

    public ReadOnlyStompInterceptor(String topic) {
        this.topic = topic;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            accessor = StompHeaderAccessor.wrap(message);
        }
        if (accessor.isHeartbeat()) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        if (command == null) {
            throw reject("Unsupported message");
        }
        switch (command) {
            case CONNECT, STOMP, UNSUBSCRIBE, DISCONNECT -> {
                return message;
            }
            case SUBSCRIBE -> {
                if (topic.equals(accessor.getDestination())) {
                    return message;
                }
                throw reject("Subscription not allowed");
            }
            default -> throw reject("This channel is read-only");
        }
    }

    private static MessageDeliveryException reject(String reason) {
        return new MessageDeliveryException(reason);
    }
}
