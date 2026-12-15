package com.raincheque.service;

import com.raincheque.service.QrCodeService.QrTicketClaims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class QrCodeServiceTest {

    private QrCodeService service;

    @BeforeEach
    void setUp() {
        service = withKey("unit-test-qr-key");
    }

    private static QrCodeService withKey(String key) {
        QrCodeService s = new QrCodeService();
        ReflectionTestUtils.setField(s, "qrSecretKey", key);
        return s;
    }

    private static String decode(String payload) {
        return new String(Base64.getDecoder().decode(payload), StandardCharsets.UTF_8);
    }

    private static String encode(String raw) {
        return Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void issuedPayloadRoundTrips() {
        String payload = service.generateTicketVerificationData(42L, "TKT-ABC123", "secret-uuid");

        Optional<QrTicketClaims> claims = service.verifyAndParse(payload);

        assertThat(claims).isPresent();
        assertThat(claims.get().ticketId()).isEqualTo(42L);
        assertThat(claims.get().ticketCode()).isEqualTo("TKT-ABC123");
        assertThat(claims.get().qrSecret()).isEqualTo("secret-uuid");
        assertThat(service.verifyTicket(payload)).isTrue();
    }

    @Test
    void surroundingWhitespaceFromScannerIsIgnored() {
        String payload = service.generateTicketVerificationData(42L, "TKT-ABC123", "secret-uuid");
        assertThat(service.verifyAndParse("  " + payload + "\n")).isPresent();
    }

    @Test
    void changedFieldBreaksSignature() {
        String raw = decode(service.generateTicketVerificationData(42L, "TKT-ABC123", "secret-uuid"));

        assertThat(service.verifyAndParse(encode(raw.replace("42|", "43|")))).isEmpty();
        assertThat(service.verifyAndParse(encode(raw.replace("TKT-ABC123", "TKT-ABC124")))).isEmpty();
        assertThat(service.verifyAndParse(encode(raw.replace("secret-uuid", "secret-uuie")))).isEmpty();
    }

    @Test
    void payloadSignedWithAnotherKeyIsRejected() {
        String payload = withKey("other-key").generateTicketVerificationData(42L, "TKT-ABC123", "secret-uuid");
        assertThat(service.verifyAndParse(payload)).isEmpty();
    }

    @Test
    void malformedInputIsRejectedWithoutThrowing() {
        assertThat(service.verifyAndParse(null)).isEmpty();
        assertThat(service.verifyAndParse("")).isEmpty();
        assertThat(service.verifyAndParse("   ")).isEmpty();
        assertThat(service.verifyAndParse("not base64 !!")).isEmpty();
        assertThat(service.verifyAndParse(encode("only|three|parts"))).isEmpty();
        assertThat(service.verifyAndParse(encode("1|2|3|4|5|6"))).isEmpty();
        assertThat(service.verifyAndParse(encode("1|TKT|s||sig"))).isEmpty();
        assertThat(service.verifyAndParse("https://example.com/ticket/42")).isEmpty();
    }

    @Test
    void nonPositiveTicketIdIsRejectedEvenIfSigned() {
        String zero = service.generateTicketVerificationData(0L, "TKT-ABC123", "secret-uuid");
        String negative = service.generateTicketVerificationData(-5L, "TKT-ABC123", "secret-uuid");
        assertThat(service.verifyAndParse(zero)).isEmpty();
        assertThat(service.verifyAndParse(negative)).isEmpty();
    }

    @Test
    void oversizedPayloadIsRejectedBeforeDecoding() {
        assertThat(service.verifyAndParse("A".repeat(QrCodeService.MAX_PAYLOAD_LENGTH + 4))).isEmpty();
    }

    @Test
    void claimsToStringDoesNotExposeSecret() {
        QrTicketClaims claims = service.verifyAndParse(
                service.generateTicketVerificationData(42L, "TKT-ABC123", "secret-uuid")).orElseThrow();
        assertThat(claims.toString()).doesNotContain("secret-uuid");
    }
}
