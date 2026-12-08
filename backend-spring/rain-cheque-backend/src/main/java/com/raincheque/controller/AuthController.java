package com.raincheque.controller;

import com.raincheque.dto.AuthRequest;
import com.raincheque.dto.AuthResponse;
import com.raincheque.entity.User;
import com.raincheque.observability.LogMasking;
import com.raincheque.repository.UserRepository;
import com.raincheque.security.JwtService;
import io.jsonwebtoken.JwtException;
import org.springframework.security.authentication.BadCredentialsException;
import com.raincheque.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Slf4j
public class AuthController {

    private final UserService userService;
    private final JwtService jwtService;
    private final UserRepository userRepository;

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody AuthRequest request) {
        log.info("Registration attempt for email: {}", LogMasking.maskEmail(request.getEmail()));

        User user = userService.registerUser(
                request.getEmail(),
                request.getPassword(),
                request.getFullName()
        );

        String token = jwtService.generateToken(user);
        String refreshToken = jwtService.generateRefreshToken(user);

        AuthResponse response = AuthResponse.builder()
                .token(token)
                .refreshToken(refreshToken)
                .email(user.getEmail())
                .fullName(user.getFullName())
                .role(user.getRole().name())
                .build();

        log.info("Registration successful for userId={}", user.getId());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody AuthRequest request) {
        log.info("Login attempt for email: {}", LogMasking.maskEmail(request.getEmail()));

        User user = userService.authenticateUser(request.getEmail(), request.getPassword());

        String token = jwtService.generateToken(user);
        String refreshToken = jwtService.generateRefreshToken(user);

        AuthResponse response = AuthResponse.builder()
                .token(token)
                .refreshToken(refreshToken)
                .email(user.getEmail())
                .fullName(user.getFullName())
                .role(user.getRole().name())
                .build();

        log.info("Login successful for userId={}", user.getId());
        return ResponseEntity.ok(response);
    }

    /** Body for {@code POST /api/v1/auth/refresh}. */
    public record RefreshRequest(String refreshToken) {}

    /**
     * Exchanges a valid refresh token for a new access token. Only tokens with
     * {@code token_type=refresh} are accepted; anything else (including access tokens) gets 401.
     * The refresh token is not rotated: the same one is returned and stays valid until it expires.
     */
    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@RequestBody(required = false) RefreshRequest request) {
        String refreshToken = request == null ? null : request.refreshToken();
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new BadCredentialsException("Missing refresh token");
        }
        String accessToken;
        try {
            accessToken = jwtService.refreshToken(refreshToken);
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("Refresh rejected: {}", e.getClass().getSimpleName());
            throw new BadCredentialsException("Invalid refresh token");
        }
        User user = userRepository.findByEmail(jwtService.extractUsername(accessToken))
                .orElseThrow(() -> new BadCredentialsException("Invalid refresh token"));

        return ResponseEntity.ok(AuthResponse.builder()
                .token(accessToken)
                .refreshToken(refreshToken)
                .email(user.getEmail())
                .fullName(user.getFullName())
                .role(user.getRole().name())
                .build());
    }
}
