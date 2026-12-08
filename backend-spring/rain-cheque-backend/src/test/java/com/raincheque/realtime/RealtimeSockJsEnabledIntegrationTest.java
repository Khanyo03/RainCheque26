package com.raincheque.realtime;

import com.raincheque.RainChequeBackendApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;

/** SockJS endpoint when explicitly enabled with raincheque.realtime.sockjs-enabled=true. */
@SpringBootTest(classes = RainChequeBackendApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "management.health.mail.enabled=false",
                "spring.datasource.url=jdbc:h2:mem:realtimesockjs;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.sql.init.mode=never",
                "spring.data.redis.repositories.enabled=false",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
                "raincheque.kafka.enabled=false",
                "raincheque.location.enabled=false",
                "raincheque.realtime.enabled=true",
                "raincheque.realtime.sockjs-enabled=true",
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
class RealtimeSockJsEnabledIntegrationTest {

    @MockitoBean
    private JavaMailSender javaMailSender;

    @Autowired
    private TestRestTemplate rest;

    @Test
    void sockJsInfoIsServedWhenEnabled() {
        ResponseEntity<String> response = rest.getForEntity("/ws-sockjs/info", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
    }
}
