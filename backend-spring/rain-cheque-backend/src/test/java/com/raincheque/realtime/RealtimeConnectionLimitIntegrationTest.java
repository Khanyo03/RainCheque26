package com.raincheque.realtime;

import com.raincheque.RainChequeBackendApplication;
import org.apache.tomcat.websocket.Constants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/** Per-IP concurrent WebSocket cap, set to 2 here to keep the test short. */
@SpringBootTest(classes = RainChequeBackendApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "management.health.mail.enabled=false",
                "spring.datasource.url=jdbc:h2:mem:realtimelimit;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.sql.init.mode=never",
                "spring.data.redis.repositories.enabled=false",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
                "raincheque.kafka.enabled=false",
                "raincheque.location.enabled=false",
                "raincheque.realtime.enabled=true",
                "raincheque.ratelimit.websocket.max-connections-per-ip=2",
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
class RealtimeConnectionLimitIntegrationTest {

    /** Generous for slow Windows machines; see RealtimeWebSocketIntegrationTest. */
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @MockitoBean
    private JavaMailSender javaMailSender;

    @LocalServerPort private int port;

    private WebSocketStompClient client;
    private ThreadPoolTaskScheduler clientScheduler;

    @BeforeEach
    void startClient() {
        StandardWebSocketClient webSocketClient = new StandardWebSocketClient();
        webSocketClient.setUserProperties(
                Map.of(Constants.IO_TIMEOUT_MS_PROPERTY, String.valueOf(TIMEOUT.toMillis())));
        client = new WebSocketStompClient(webSocketClient);
        clientScheduler = new ThreadPoolTaskScheduler();
        clientScheduler.setPoolSize(1);
        clientScheduler.setThreadNamePrefix("test-limit-client-");
        clientScheduler.initialize();
        client.setTaskScheduler(clientScheduler);
    }

    @AfterEach
    void stop() {
        client.stop();
        clientScheduler.shutdown();
    }

    private StompSession connect() throws Exception {
        return client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(),
                new StompHeaders(), new StompSessionHandlerAdapter() { })
                .get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Test
    void handshakeBeyondLimitFailsAndSlotIsFreedOnClose() throws Exception {
        StompSession first = connect();
        StompSession second = connect();
        assertThat(first.isConnected()).isTrue();
        assertThat(second.isConnected()).isTrue();

        // HTTP 429 on the upgrade surfaces as a failed handshake (DeploymentException cause).
        assertThatThrownBy(this::connect).isInstanceOf(ExecutionException.class);

        first.disconnect();
        // The server frees the slot when it sees the close, which is asynchronous.
        StompSession[] replacement = new StompSession[1];
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(200)).ignoreExceptions()
                .until(() -> (replacement[0] = connect()).isConnected());
        replacement[0].disconnect();
        second.disconnect();
    }
}
