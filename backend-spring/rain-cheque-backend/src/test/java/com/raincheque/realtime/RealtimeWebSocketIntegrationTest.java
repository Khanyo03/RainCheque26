package com.raincheque.realtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.raincheque.RainChequeBackendApplication;
import com.raincheque.discovery.DiscoveryEventSummary;
import org.apache.tomcat.websocket.Constants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.messaging.converter.CompositeMessageConverter;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Public read-only WebSocket endpoint, with realtime enabled and location (Postgres) disabled. */
@SpringBootTest(classes = RainChequeBackendApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "management.health.mail.enabled=false",
                "spring.datasource.url=jdbc:h2:mem:realtimews;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.sql.init.mode=never",
                "spring.data.redis.repositories.enabled=false",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
                "raincheque.kafka.enabled=false",
                "raincheque.location.enabled=false",
                "raincheque.realtime.enabled=true",
                // Some tests leave sessions open until the client stops; the cap has its own test class.
                "raincheque.ratelimit.websocket.max-connections-per-ip=100",
                "raincheque.realtime.allowed-origins=http://allowed.example",
                "app.cors.allowed-origins=http://allowed.example",
                "payment.default-provider=STRIPE",
                "payment.providers.STRIPE.enabled=false",
                "payment.providers.STRIPE.api-key=sk_test_fake",
                "payment.providers.STRIPE.webhook-secret=whsec_test_fake",
                "payment.providers.PAYSTACK.api-key=sk_test_fake_paystack",
                "payment.providers.PAYSTACK.webhook-secret=whsec_test_fake_paystack"
        })
@ActiveProfiles("dev")
class RealtimeWebSocketIntegrationTest {

    private static final String TOPIC = "/topic/discovery/events";

    /*
     * Generous timeouts on purpose. On a slow local Windows machine the server's first WebSocket
     * handshakes (security filter chain, class loading, JIT) can take longer than Tomcat's 5 s client
     * IO timeout, which fails the handshake with "HTTP upgrade to WebSocket failed ... Status Code [0]".
     * CI is much faster. Passing tests return as soon as their condition is met, so only failures pay
     * the full wait.
     */
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    /** Set once per test class after the first successful warm-up handshake. */
    private static volatile boolean warmedUp;

    @MockitoBean
    private JavaMailSender javaMailSender;

    @LocalServerPort private int port;
    @Autowired private SimpMessagingTemplate messagingTemplate;
    @Autowired private TestRestTemplate rest;
    @Autowired private ApplicationContext context;
    @Autowired private MeterRegistry meterRegistry;

    private WebSocketStompClient client;
    private ThreadPoolTaskScheduler clientScheduler;

    @BeforeEach
    void startClient() {
        StandardWebSocketClient webSocketClient = new StandardWebSocketClient();
        // Tomcat client waits this long for the HTTP upgrade response (default 5 s). The value must be a String.
        webSocketClient.setUserProperties(
                Map.of(Constants.IO_TIMEOUT_MS_PROPERTY, String.valueOf(TIMEOUT.toMillis())));
        client = new WebSocketStompClient(webSocketClient);
        clientScheduler = new ThreadPoolTaskScheduler();
        clientScheduler.setPoolSize(1);
        clientScheduler.setThreadNamePrefix("test-stomp-client-");
        clientScheduler.initialize();
        client.setTaskScheduler(clientScheduler);
        // String first so String sends stay text/plain; Jackson handles application/json frames (e.g. JsonNode).
        client.setMessageConverter(new CompositeMessageConverter(
                List.of(new StringMessageConverter(), new MappingJackson2MessageConverter())));
        warmUpOnce();
    }

    /**
     * Pays the server's cold-start cost once, before the first real test: one handshake plus STOMP
     * CONNECT (the future completes on CONNECTED), then DISCONNECT. It uses no Origin header, like the
     * main tests. A failure here fails the test with a clear message rather than being swallowed.
     */
    private void warmUpOnce() {
        if (warmedUp) {
            return;
        }
        try {
            StompSession session = connect(new WebSocketHttpHeaders(), new StompSessionHandlerAdapter() { })
                    .get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            session.disconnect();
        } catch (Exception e) {
            throw new AssertionError("WebSocket warm-up (handshake + STOMP CONNECT to " + url()
                    + ") did not complete within " + TIMEOUT, e);
        }
        warmedUp = true;
    }

    @AfterEach
    void stop() {
        if (client != null) {
            client.stop();
        }
        if (clientScheduler != null) {
            clientScheduler.shutdown();
        }
    }

    private String url() {
        return "ws://localhost:" + port + "/ws";
    }

    private CompletableFuture<StompSession> connect(WebSocketHttpHeaders headers,
                                                     StompSessionHandlerAdapter handler) {
        return client.connectAsync(url(), headers, new StompHeaders(), handler);
    }

    /**
     * Records the first session-level event the client sees: a server ERROR frame, a client-side
     * exception while handling a frame, or a transport error (including the server closing the
     * connection). Everything completes the same future, so a rejection test never hangs silently
     * and its failure message says what actually happened.
     */
    private static final class SessionEvents extends StompSessionHandlerAdapter {
        final CompletableFuture<String> first = new CompletableFuture<>();

        @Override public void handleFrame(StompHeaders headers, Object payload) {
            first.complete("ERROR frame: " + headers.getFirst("message"));
        }

        @Override public void handleException(StompSession s, StompCommand command, StompHeaders headers,
                                              byte[] payload, Throwable ex) {
            first.complete("client exception handling " + command + ": " + ex);
        }

        @Override public void handleTransportError(StompSession s, Throwable ex) {
            first.complete("transport error: " + ex);
        }
    }

    private record Delivery(String contentType, JsonNode json) { }

    private static final Instant SAMPLE_AT = Instant.parse("2026-11-01T09:30:12.345678Z");

    private static DiscoveryEventUpdate sampleUpdate() {
        DiscoveryEventSummary summary = new DiscoveryEventSummary(42L, 3, "Summer Fest", "Music", "Arena",
                Instant.parse("2026-12-20T16:00:00Z"), null, -33.9, 18.4, null, new BigDecimal("120.50"),
                "/events/42");
        return DiscoveryEventUpdate.upserted(summary, SAMPLE_AT);
    }

    /**
     * Subscribes to the public topic and waits until a published update arrives. This proves the
     * server has processed this session's CONNECT and SUBSCRIBE.
     *
     * <p>Spring's simple broker never sends RECEIPT frames for SUBSCRIBE (only DISCONNECT gets one), so
     * there is no receipt to wait for. Instead it re-publishes every 200 ms until the subscriber
     * receives a message. Any session-level event (ERROR frame, client exception, transport error)
     * fails the wait immediately.
     */
    private Delivery subscribeAndAwaitDelivery(StompSession session, SessionEvents events) {
        DiscoveryEventUpdate update = sampleUpdate();
        return subscribeAndAwaitFirst(session, events, () -> messagingTemplate.convertAndSend(TOPIC, update))
                .poll();
    }

    /**
     * Subscribes, then calls {@code publish} every 200 ms until the first delivery arrives (see
     * {@link #subscribeAndAwaitDelivery}). Returns the queue of all deliveries on this subscription,
     * with the first one at its head. Later entries may be duplicates of the re-published message.
     */
    private BlockingQueue<Delivery> subscribeAndAwaitFirst(StompSession session, SessionEvents events,
                                                           Runnable publish) {
        BlockingQueue<Delivery> received = new LinkedBlockingQueue<>();
        session.subscribe(TOPIC, new StompFrameHandler() {
            @Override public Type getPayloadType(StompHeaders headers) { return JsonNode.class; }
            @Override public void handleFrame(StompHeaders headers, Object payload) {
                received.add(new Delivery(String.valueOf(headers.getContentType()), (JsonNode) payload));
            }
        });
        await().atMost(TIMEOUT)
                .pollDelay(Duration.ZERO)
                .pollInterval(Duration.ofMillis(200))
                .until(() -> {
                    if (events.first.isDone()) {
                        throw new AssertionError("Session failed: " + events.first.getNow(null));
                    }
                    if (received.isEmpty()) {
                        publish.run();
                    }
                    return !received.isEmpty();
                });
        return received;
    }

    private static List<String> keys(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    /**
     * Spring 6.2 behaviour for a frame rejected by a client-inbound interceptor: StompSubProtocolHandler
     * catches the MessageDeliveryException, sends an ERROR frame whose {@code message} header is the
     * exception message, then closes the WebSocket with PROTOCOL_ERROR. A frame that was accepted
     * produces neither, so this fails if the interceptor let the frame through.
     */
    private static void assertRejected(StompSession session, SessionEvents events, String reason) {
        assertThat(events.first)
                .as("first session event after the rejected frame")
                .succeedsWithin(TIMEOUT)
                .isEqualTo("ERROR frame: " + reason);
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(session.isConnected())
                        .as("server closes the session after the ERROR frame").isFalse());
    }

    @Test
    void connectsWithoutJwtSubscribesAndReceivesJson() throws Exception {
        SessionEvents events = new SessionEvents();
        StompSession session = connect(new WebSocketHttpHeaders(), events).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);

        Delivery delivery = subscribeAndAwaitDelivery(session, events);
        assertThat(events.first).isNotDone();

        assertThat(delivery.contentType()).startsWith("application/json");
        JsonNode json = delivery.json();
        assertThat(json.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("type", "eventId", "version", "occurredAt", "summary");
        assertThat(json.get("type").asText()).isEqualTo("EVENT_UPSERTED");
        assertThat(json.get("eventId").asLong()).isEqualTo(42);
        assertThat(json.get("occurredAt").isTextual()).isTrue();
        assertThat(Instant.parse(json.get("occurredAt").asText())).isEqualTo(SAMPLE_AT);
        assertThat(json.get("summary").get("title").asText()).isEqualTo("Summer Fest");
    }

    @Test
    void stompBroadcasterIsTheOnlyBroadcasterAndDeliversRemoveAndUpsert() throws Exception {
        assertThat(context.getBeansOfType(RealtimeBroadcaster.class)).hasSize(1);
        RealtimeBroadcaster broadcaster = context.getBean(RealtimeBroadcaster.class);
        assertThat(broadcaster).isInstanceOf(StompRealtimeBroadcaster.class);

        SessionEvents events = new SessionEvents();
        StompSession session = connect(new WebSocketHttpHeaders(), events).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);

        DiscoveryEventUpdate removed = DiscoveryEventUpdate.removed(77L, 5, SAMPLE_AT);
        BlockingQueue<Delivery> deliveries =
                subscribeAndAwaitFirst(session, events, () -> broadcaster.broadcast(removed));

        JsonNode remove = deliveries.take().json();
        assertThat(keys(remove)).containsExactlyInAnyOrder("type", "eventId", "version", "occurredAt", "summary");
        assertThat(remove.get("type").asText()).isEqualTo("EVENT_REMOVED");
        assertThat(remove.get("eventId").asLong()).isEqualTo(77);
        assertThat(remove.get("version").asLong()).isEqualTo(5);
        assertThat(Instant.parse(remove.get("occurredAt").asText())).isEqualTo(SAMPLE_AT);
        assertThat(remove.get("summary").isNull()).as("summary is JSON null, not missing").isTrue();

        broadcaster.broadcast(sampleUpdate());

        // Skip any duplicate removals published while waiting for the first delivery.
        Delivery next;
        do {
            next = deliveries.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            assertThat(next).as("upsert delivered within " + TIMEOUT).isNotNull();
        } while ("EVENT_REMOVED".equals(next.json().get("type").asText())
                && next.json().get("eventId").asLong() == 77);

        assertThat(next.contentType()).startsWith("application/json");
        JsonNode upsert = next.json();
        assertThat(keys(upsert)).containsExactlyInAnyOrder("type", "eventId", "version", "occurredAt", "summary");
        assertThat(upsert.get("type").asText()).isEqualTo("EVENT_UPSERTED");
        assertThat(upsert.get("eventId").asLong()).isEqualTo(42);
        assertThat(upsert.get("version").asLong()).isEqualTo(3);
        assertThat(keys(upsert.get("summary"))).containsExactlyInAnyOrder("id", "version", "title", "category",
                "venueName", "startTime", "endTime", "latitude", "longitude", "distanceMeters", "minPrice",
                "detailsPath");
        assertThat(upsert.get("summary").get("title").asText()).isEqualTo("Summer Fest");
        assertThat(events.first).isNotDone();

        // Counters live in the application's MeterRegistry, not a private fallback registry.
        assertThat(meterRegistry.get(StompRealtimeBroadcaster.METRIC_NAME)
                .tag("type", "removed").tag("outcome", "sent").counter().count()).isGreaterThanOrEqualTo(1);
        assertThat(meterRegistry.get(StompRealtimeBroadcaster.METRIC_NAME)
                .tag("type", "upserted").tag("outcome", "sent").counter().count()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void sendIsRejectedWithErrorFrame() throws Exception {
        SessionEvents events = new SessionEvents();
        StompSession session = connect(new WebSocketHttpHeaders(), events).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        // The session works for reading before we try to write.
        subscribeAndAwaitDelivery(session, events);

        session.send("/app/anything", "hello");

        assertRejected(session, events, "This channel is read-only");
    }

    @Test
    void subscribeToOtherTopicIsRejected() throws Exception {
        SessionEvents events = new SessionEvents();
        StompSession session = connect(new WebSocketHttpHeaders(), events).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        // The allowed topic works on this session; only the other destination is refused.
        subscribeAndAwaitDelivery(session, events);

        session.subscribe("/topic/other", new StompSessionHandlerAdapter() { });

        assertRejected(session, events, "Subscription not allowed");
    }

    @Test
    void disallowedOriginIsRejectedAtHandshake() {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin("http://evil.example");
        assertThatThrownBy(() -> connect(headers, new StompSessionHandlerAdapter() { }).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
                .isInstanceOf(ExecutionException.class);
    }

    @Test
    void allowedOriginIsAccepted() throws Exception {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin("http://allowed.example");
        StompSession session = connect(headers, new StompSessionHandlerAdapter() { }).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        assertThat(session.isConnected()).isTrue();
    }

    @Test
    void sockJsEndpointIsAbsentByDefault() {
        // SockJS is opt-in (raincheque.realtime.sockjs-enabled=false), so neither permit nor handler exists.
        ResponseEntity<String> response = rest.getForEntity("/ws-sockjs/info", String.class);
        assertThat(response.getStatusCode().value()).isIn(401, 403, 404);
    }
}
