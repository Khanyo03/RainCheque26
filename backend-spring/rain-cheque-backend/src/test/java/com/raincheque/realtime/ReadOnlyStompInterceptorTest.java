package com.raincheque.realtime;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReadOnlyStompInterceptorTest {

    private static final String TOPIC = "/topic/discovery/events";
    private final ReadOnlyStompInterceptor interceptor = new ReadOnlyStompInterceptor(TOPIC);

    private Message<byte[]> frame(StompCommand command, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        if (destination != null) {
            accessor.setDestination(destination);
        }
        accessor.setSessionId("s1");
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    void allowsConnectUnsubscribeAndDisconnect() {
        for (StompCommand c : new StompCommand[] {StompCommand.CONNECT, StompCommand.STOMP,
                StompCommand.UNSUBSCRIBE, StompCommand.DISCONNECT}) {
            Message<byte[]> m = frame(c, null);
            assertThat(interceptor.preSend(m, null)).isSameAs(m);
        }
    }

    @Test
    void allowsSubscribeToConfiguredTopic() {
        Message<byte[]> m = frame(StompCommand.SUBSCRIBE, TOPIC);
        assertThat(interceptor.preSend(m, null)).isSameAs(m);
    }

    @Test
    void rejectsSubscribeToOtherDestinations() {
        for (String dest : new String[] {"/topic/other", "/topic/**", "/topic/discovery/events/x",
                "/topic/discovery/*", "/queue/x", "/user/queue/x", null}) {
            assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, dest), null))
                    .as("destination %s", dest)
                    .isInstanceOf(MessageDeliveryException.class)
                    .hasMessage("Subscription not allowed");
        }
    }

    @Test
    void rejectsSendAndOtherCommands() {
        for (StompCommand c : new StompCommand[] {StompCommand.SEND, StompCommand.ACK, StompCommand.NACK,
                StompCommand.BEGIN, StompCommand.COMMIT, StompCommand.ABORT}) {
            assertThatThrownBy(() -> interceptor.preSend(frame(c, TOPIC), null))
                    .as("command %s", c)
                    .isInstanceOf(MessageDeliveryException.class)
                    .hasMessage("This channel is read-only");
        }
    }

    @Test
    void allowsHeartbeat() {
        StompHeaderAccessor accessor = StompHeaderAccessor.createForHeartbeat();
        accessor.setSessionId("s1");
        Message<byte[]> m = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        assertThat(interceptor.preSend(m, null)).isSameAs(m);
    }

    @Test
    void rejectsMessageWithoutStompCommand() {
        Message<byte[]> m = MessageBuilder.withPayload(new byte[0]).build();
        assertThatThrownBy(() -> interceptor.preSend(m, null)).isInstanceOf(MessageDeliveryException.class);
    }
}
