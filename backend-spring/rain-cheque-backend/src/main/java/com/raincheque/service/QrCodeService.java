package com.raincheque.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Service
@Slf4j
public class QrCodeService {
    
    @Value("${app.qr.secret}")
    private String qrSecretKey;
    
    private static final int QR_CODE_SIZE = 300;
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    /** Real payloads are about 150 characters; anything far larger is rejected before decoding. */
    static final int MAX_PAYLOAD_LENGTH = 1024;
    
    /**
     * Generate QR code as Base64 string
     * @throws IOException 
     */
    public String generateQrCodeBase64(String data) throws IOException {
        try {
            QRCodeWriter qrCodeWriter = new QRCodeWriter();
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.H);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.MARGIN, 1);
            
            BitMatrix bitMatrix = qrCodeWriter.encode(
                data, 
                BarcodeFormat.QR_CODE, 
                QR_CODE_SIZE, 
                QR_CODE_SIZE, 
                hints
            );
            
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(bitMatrix, "PNG", outputStream);
            
            return "data:image/png;base64," + 
                   Base64.getEncoder().encodeToString(outputStream.toByteArray());
            
        } catch (WriterException e) {
            log.error("Error generating QR code", e);
            throw new RuntimeException("Failed to generate QR code", e);
        }
    }
    
    /**
     * Generate ticket verification data
     */
    public String generateTicketVerificationData(Long ticketId, String ticketCode, String qrSecret) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String data = String.format("%d|%s|%s|%s", ticketId, ticketCode, qrSecret, timestamp);
        
        try {
            String signature = generateHmacSignature(data);
            return Base64.getEncoder().encodeToString((data + "|" + signature).getBytes());
        } catch (Exception e) {
            log.error("Error generating verification data", e);
            throw new RuntimeException("Failed to generate verification data", e);
        }
    }
    
    /**
     * Verify ticket authenticity
     */
    public boolean verifyTicket(String encodedData) {
        return verifyAndParse(encodedData).isPresent();
    }

    /**
     * Fields of a QR payload whose HMAC signature has been verified. The signature proves the
     * payload was issued by this server; callers must still compare ticketCode and qrSecret with
     * the stored ticket.
     */
    public record QrTicketClaims(long ticketId, String ticketCode, String qrSecret, String issuedAt) {
        @Override
        public String toString() {
            // Never expose the secret in logs or exception messages.
            return "QrTicketClaims[ticketId=" + ticketId + "]";
        }
    }

    /**
     * Decodes and verifies a ticket QR payload: {@code Base64(ticketId|ticketCode|qrSecret|issuedAt|signature)},
     * where signature is Base64(HMAC-SHA256) of the first four fields. The signature comparison is
     * constant-time. Returns empty for anything malformed, oversized or wrongly signed. Never logs
     * the payload.
     */
    public Optional<QrTicketClaims> verifyAndParse(String encodedData) {
        if (encodedData == null) {
            return Optional.empty();
        }
        String trimmed = encodedData.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_PAYLOAD_LENGTH) {
            return Optional.empty();
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(trimmed), StandardCharsets.UTF_8);
            String[] parts = decoded.split("\\|", -1);
            if (parts.length != 5) {
                return Optional.empty();
            }
            for (String part : parts) {
                if (part.isEmpty()) {
                    return Optional.empty();
                }
            }

            String data = String.join("|", parts[0], parts[1], parts[2], parts[3]);
            byte[] expected = generateHmacSignature(data).getBytes(StandardCharsets.US_ASCII);
            byte[] provided = parts[4].getBytes(StandardCharsets.US_ASCII);
            if (!MessageDigest.isEqual(expected, provided)) {
                return Optional.empty();
            }

            long ticketId = Long.parseLong(parts[0]);
            if (ticketId <= 0) {
                return Optional.empty();
            }
            return Optional.of(new QrTicketClaims(ticketId, parts[1], parts[2], parts[3]));
        } catch (IllegalArgumentException e) {
            // Bad Base64 or a non-numeric ticket ID (NumberFormatException). Expected for junk scans.
            log.debug("Rejected QR payload: {}", e.getClass().getSimpleName());
            return Optional.empty();
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            log.error("QR signature verification unavailable: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }
    
    private String generateHmacSignature(String data) 
            throws NoSuchAlgorithmException, InvalidKeyException {
        Mac mac = Mac.getInstance(HMAC_ALGORITHM);
        SecretKeySpec secretKeySpec = new SecretKeySpec(
            qrSecretKey.getBytes(), 
            HMAC_ALGORITHM
        );
        mac.init(secretKeySpec);
        byte[] hmacBytes = mac.doFinal(data.getBytes());
        return Base64.getEncoder().encodeToString(hmacBytes);
    }
}