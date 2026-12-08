package com.raincheque.security;

import com.raincheque.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Issues and validates JWTs.
 * <p>
 * Every token carries {@code iss}, {@code aud} and a {@code token_type} claim ({@code access} or
 * {@code refresh}). Parsing verifies the signature, expiry (with {@code app.jwt.clock-skew-seconds}
 * of tolerance), issuer and audience; any failure throws {@link JwtException}. Expiry is checked
 * only by the parser, so the clock skew applies in one place.
 */
@Service
public class JwtService {

    public static final String TOKEN_TYPE_CLAIM = "token_type";
    public static final String ACCESS = "access";
    public static final String REFRESH = "refresh";

    @Value("${spring.security.jwt.secret}")
    private String secretKey;

    @Value("${spring.security.jwt.expiration:86400000}")
    private long jwtExpiration;

    @Value("${spring.security.jwt.refresh-expiration:604800000}")
    private long refreshExpiration;

    @Value("${app.jwt.clock-skew-seconds:30}")
    private long clockSkewSeconds;

    @Value("${app.jwt.issuer:raincheque-api}")
    private String issuer;

    @Value("${app.jwt.audience:raincheque-web}")
    private String audience;

    private SecretKey signingKey;

    @PostConstruct
    void validateAndInitKey() {
        byte[] keyBytes = secretKey.getBytes();
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                "JWT secret must be at least 256 bits (32 bytes). Current length: " + keyBytes.length + " bytes. " +
                "Set SPRING_SECURITY_JWT_SECRET to a value with at least 32 characters."
            );
        }
        if (clockSkewSeconds < 0) {
            throw new IllegalStateException("app.jwt.clock-skew-seconds must be >= 0");
        }
        this.signingKey = new SecretKeySpec(keyBytes, "HmacSHA256");
    }

    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }

    public String generateToken(User user) {
        return generateToken(new HashMap<>(), user);
    }

    public String generateToken(Map<String, Object> extraClaims, User user) {
        return buildToken(extraClaims, user.getEmail(), ACCESS, jwtExpiration);
    }

    public String generateRefreshToken(User user) {
        return buildToken(new HashMap<>(), user.getEmail(), REFRESH, refreshExpiration);
    }

    private String buildToken(Map<String, Object> extraClaims, String subject, String type, long expiration) {
        Date now = new Date();
        Date exp = new Date(now.getTime() + expiration);

        return Jwts.builder()
                .claims().add(extraClaims).and()
                .claim(TOKEN_TYPE_CLAIM, type)
                .subject(subject)
                .issuer(issuer)
                .audience().add(audience).and()
                .issuedAt(now)
                .expiration(exp)
                .signWith(signingKey)
                .compact();
    }

    /** True if the token parses (signature, expiry with skew, iss, aud), is an access token, and matches the user. */
    public boolean isTokenValid(String token, UserDetails userDetails) {
        Claims claims = extractAllClaims(token);
        return ACCESS.equals(claims.get(TOKEN_TYPE_CLAIM, String.class))
                && userDetails.getUsername().equals(claims.getSubject());
    }

    /** True if the token parses and has the given {@code token_type}. Never throws. */
    public boolean isTokenOfType(String token, String type) {
        try {
            return type.equals(extractAllClaims(token).get(TOKEN_TYPE_CLAIM, String.class));
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(signingKey)
                .clockSkewSeconds(clockSkewSeconds)
                .requireIssuer(issuer)
                .requireAudience(audience)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean validateToken(String token) {
        try {
            extractAllClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public String getUserEmailFromToken(String token) {
        return extractUsername(token);
    }

    public long getExpirationTime() {
        return jwtExpiration;
    }

    /**
     * Issues a new access token for the subject of a valid refresh token. Only the subject is carried
     * over; no other claims are copied. The refresh token itself is not rotated.
     *
     * @throws JwtException if the token is invalid or is not a refresh token
     */
    public String refreshToken(String refreshToken) {
        Claims claims = extractAllClaims(refreshToken);
        if (!REFRESH.equals(claims.get(TOKEN_TYPE_CLAIM, String.class))) {
            throw new JwtException("Not a refresh token");
        }
        return buildToken(new HashMap<>(), claims.getSubject(), ACCESS, jwtExpiration);
    }
}
