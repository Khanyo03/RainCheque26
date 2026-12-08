package com.raincheque.security;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.raincheque.RainChequeBackendApplication;
import com.raincheque.entity.User;
import com.raincheque.repository.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 6: JWT validation and authorisation regression tests.
 * Missing/invalid credentials on protected routes yield 401; an authenticated user without the role gets 403.
 */
@SpringBootTest(classes = RainChequeBackendApplication.class, properties = {
        "management.health.mail.enabled=false",
        "payment.providers.PAYSTACK.api-key=sk_test_fake_paystack",
        "payment.providers.PAYSTACK.webhook-secret=whsec_test_fake_paystack"
})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class JwtValidationSecurityTest {

    private static final String PROTECTED = "/api/v1/tickets";
    private static final String ADMIN = "/api/v1/admin/events";
    private static final String ISS = "raincheque-api";
    private static final String AUD = "raincheque-web";
    private static final String DISCOVERY = "/api/v1/discovery/events/nearby?lat=-26.2&lng=28.0&radiusKm=5";

    @MockitoBean
    private JavaMailSender javaMailSender;
    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Value("${spring.security.jwt.secret}") private String secret;

    private User user;
    private User admin;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        user = ensureUser("p6-user@example.com", User.Role.USER);
        admin = ensureUser("p6-admin@example.com", User.Role.ADMIN);
        appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(JwtAuthenticationFilter.class)).addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(JwtAuthenticationFilter.class)).detachAppender(appender);
    }

    private User ensureUser(String email, User.Role role) {
        return userRepository.findByEmail(email).orElseGet(() -> userRepository.save(User.builder()
                .email(email).passwordHash(passwordEncoder.encode("password123"))
                .fullName("P6 " + role).role(role).emailVerified(true).build()));
    }

    private String expiredToken() {
        SecretKeySpec key = new SecretKeySpec(secret.getBytes(), "HmacSHA256");
        return Jwts.builder().subject(user.getEmail())
                .issuedAt(new Date(System.currentTimeMillis() - 7_200_000))
                .expiration(new Date(System.currentTimeMillis() - 3_600_000))
                .signWith(key).compact();
    }

    private String wrongKeyToken() {
        SecretKeySpec key = new SecretKeySpec(
                "a-completely-different-secret-key-of-32-plus-bytes".getBytes(), "HmacSHA256");
        return Jwts.builder().subject(user.getEmail())
                .expiration(new Date(System.currentTimeMillis() + 3_600_000)).signWith(key).compact();
    }

    private String algNoneToken() {
        Base64.Encoder enc = Base64.getUrlEncoder().withoutPadding();
        String header = enc.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String body = enc.encodeToString(("{\"sub\":\"" + user.getEmail() + "\",\"exp\":"
                + (System.currentTimeMillis() / 1000 + 3600) + "}").getBytes(StandardCharsets.UTF_8));
        return header + "." + body + ".";
    }

    private List<String> badTokens() {
        return List.of(expiredToken(), wrongKeyToken(), algNoneToken(), "not.a.jwt", "garbage");
    }

    /** Correctly signed token; null iss/aud/type are omitted. exp is relative to now. */
    private String token(String iss, String aud, String type, long expOffsetMillis) {
        long now = System.currentTimeMillis();
        var b = Jwts.builder().subject(user.getEmail())
                .issuedAt(new Date(now - 3_600_000))
                .expiration(new Date(now + expOffsetMillis));
        if (iss != null) b.issuer(iss);
        if (aud != null) b.audience().add(aud).and();
        if (type != null) b.claim(JwtService.TOKEN_TYPE_CLAIM, type);
        return b.signWith(new SecretKeySpec(secret.getBytes(), "HmacSHA256")).compact();
    }

    private int protectedStatus(String t) throws Exception {
        return mockMvc.perform(get(PROTECTED).header("Authorization", "Bearer " + t))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void clockSkew_expired10sAgoAccepted_expired2minRejected() throws Exception {
        assertThat(protectedStatus(token(ISS, AUD, "access", -10_000))).isNotIn(401, 403);
        assertThat(protectedStatus(token(ISS, AUD, "access", -120_000))).isEqualTo(401);
    }

    @Test
    void wrongOrMissingIssuerOrAudience_rejected() throws Exception {
        List<String> tokens = List.of(
                token("someone-else", AUD, "access", 3_600_000),
                token(null, AUD, "access", 3_600_000),
                token(ISS, "other-client", "access", 3_600_000),
                token(ISS, null, "access", 3_600_000));
        for (String t : tokens) {
            assertThat(jwtService.validateToken(t)).isFalse();
            assertThat(protectedStatus(t)).isEqualTo(401);
        }
        // Control: same shape with correct iss/aud is accepted.
        assertThat(protectedStatus(token(ISS, AUD, "access", 3_600_000))).isNotIn(401, 403);
    }

    @Test
    void issuedTokens_carryIssuerAudienceAndType() {
        String access = jwtService.generateToken(user);
        String issuer = jwtService.extractClaim(access, Claims::getIssuer);
        Set<String> audience = jwtService.extractClaim(access, Claims::getAudience);
        assertThat(issuer).isEqualTo(ISS);
        assertThat(audience).containsExactly(AUD);
        assertThat(jwtService.isTokenOfType(access, JwtService.ACCESS)).isTrue();
        assertThat(jwtService.isTokenOfType(jwtService.generateRefreshToken(user), JwtService.REFRESH)).isTrue();
    }

    @Test
    void refreshToken_onProtectedRoute_returns401() throws Exception {
        assertThat(protectedStatus(jwtService.generateRefreshToken(user))).isEqualTo(401);
        // Untyped token (pre-release shape) is not an access token either.
        assertThat(protectedStatus(token(ISS, AUD, null, 3_600_000))).isEqualTo(401);
    }

    @Test
    void accessToken_onRefreshEndpoint_returns401() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + jwtService.generateToken(user) + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void validRefresh_returnsWorkingAccessToken() throws Exception {
        String refresh = jwtService.generateRefreshToken(user);
        String body = mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refresh + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").value(refresh))
                .andReturn().getResponse().getContentAsString();
        String access = com.jayway.jsonpath.JsonPath.read(body, "$.token");
        assertThat(jwtService.isTokenOfType(access, JwtService.ACCESS)).isTrue();
        assertThat(protectedStatus(access)).isNotIn(401, 403);
    }

    @Test
    void errorBodies_useStandardErrorResponseShape() throws Exception {
        mockMvc.perform(get(PROTECTED))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Authentication failed"))
                .andExpect(jsonPath("$.fieldErrors").value(org.hamcrest.Matchers.nullValue()));
        mockMvc.perform(get(ADMIN).header("Authorization", "Bearer " + jwtService.generateToken(user)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("Access denied"));
    }

    @Test
    void validToken_protectedRoute_isAuthenticated() throws Exception {
        int s = mockMvc.perform(get(PROTECTED).header("Authorization", "Bearer " + jwtService.generateToken(user)))
                .andReturn().getResponse().getStatus();
        assertThat(s).isNotIn(401, 403);
    }

    @Test
    void badTokens_protectedRoute_rejected() throws Exception {
        for (String t : badTokens()) {
            mockMvc.perform(get(PROTECTED).header("Authorization", "Bearer " + t))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void badTokens_rejectedByJwtService() {
        for (String t : badTokens()) {
            assertThat(jwtService.validateToken(t)).as(t).isFalse();
        }
        assertThatThrownBy(() -> jwtService.extractUsername(algNoneToken()))
                .isInstanceOf(io.jsonwebtoken.JwtException.class);
    }

    @Test
    void badTokens_publicRoutes_treatedAsAnonymous() throws Exception {
        for (String t : badTokens()) {
            int discovery = mockMvc.perform(get(DISCOVERY).header("Authorization", "Bearer " + t))
                    .andReturn().getResponse().getStatus();
            assertThat(discovery).as("discovery with " + t).isNotIn(401, 403);
            mockMvc.perform(get("/api/v1/events").header("Authorization", "Bearer " + t))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void adminRoute_userForbidden_adminAllowed() throws Exception {
        mockMvc.perform(get(ADMIN).header("Authorization", "Bearer " + jwtService.generateToken(user)))
                .andExpect(status().isForbidden());
        int s = mockMvc.perform(get(ADMIN).header("Authorization", "Bearer " + jwtService.generateToken(admin)))
                .andReturn().getResponse().getStatus();
        assertThat(s).isNotIn(401, 403);
    }

    @Test
    void invalidTokens_produceNoErrorLogs_andNeverLogToken() throws Exception {
        List<String> tokens = badTokens();
        for (String t : tokens) {
            mockMvc.perform(get(PROTECTED).header("Authorization", "Bearer " + t));
        }
        assertThat(appender.list).noneMatch(e -> e.getLevel().isGreaterOrEqual(Level.ERROR));
        assertThat(appender.list).noneMatch(e ->
                tokens.stream().anyMatch(t -> e.getFormattedMessage().contains(t)));
    }
}
