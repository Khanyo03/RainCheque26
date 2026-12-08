package com.raincheque.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.raincheque.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.time.Instant;

/**
 * Security-layer error responses in the same {@link ErrorResponse} shape as GlobalExceptionHandler:
 * 401 "Authentication failed" when no valid credentials were presented, 403 "Access denied" when an
 * authenticated user lacks the required role.
 */
public class RestAuthErrorHandlers {

    // A plain mapper is enough: ErrorResponse holds only strings, ints and a list. Not a Spring bean,
    // so slice tests that import SecurityConfig need no extra wiring.
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AuthenticationEntryPoint entryPoint() {
        return (request, response, ex) -> write(response, HttpStatus.UNAUTHORIZED, "Authentication failed");
    }

    public AccessDeniedHandler accessDeniedHandler() {
        return (request, response, ex) -> write(response, HttpStatus.FORBIDDEN, "Access denied");
    }

    private void write(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), new ErrorResponse(
                Instant.now().toString(), status.value(), status.getReasonPhrase(), message, null));
    }
}
