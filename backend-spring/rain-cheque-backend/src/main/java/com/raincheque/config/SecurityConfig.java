package com.raincheque.config;

import com.raincheque.security.JwtAuthenticationFilter;
import com.raincheque.security.RateLimitFilter;
import com.raincheque.security.RestAuthErrorHandlers;
import com.raincheque.security.CustomUserDetailsService;
import com.raincheque.realtime.RealtimeProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.ArrayList;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(CorsProperties.class)
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthFilter;
    private final RateLimitFilter rateLimitFilter;
    private final CustomUserDetailsService userDetailsService;
    private final RealtimeProperties realtimeProperties;
    private final RestAuthErrorHandlers restAuthErrorHandlers;

    /** Request headers the frontend sends (src/services/api.js) plus the correlation ID. */
    static final List<String> ALLOWED_HEADERS = List.of(
            "Authorization", "Content-Type", "Accept", "X-Requested-With", "X-Correlation-Id");
    /** Response headers the frontend may read: ticket PDF filename and the correlation ID. */
    static final List<String> EXPOSED_HEADERS = List.of("Content-Disposition", "X-Correlation-Id");
    static final List<String> ALLOWED_METHODS = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");

    private final CorsProperties corsProperties;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthFilter, RateLimitFilter rateLimitFilter,
                          CustomUserDetailsService userDetailsService, RealtimeProperties realtimeProperties,
                          CorsProperties corsProperties) {
        this.corsProperties = corsProperties;
        this.restAuthErrorHandlers = new RestAuthErrorHandlers();
        this.jwtAuthFilter = jwtAuthFilter;
        this.rateLimitFilter = rateLimitFilter;
        this.userDetailsService = userDetailsService;
        this.realtimeProperties = realtimeProperties;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        String wsEndpoint = realtimeProperties.getEndpoint();
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(csrf -> csrf.disable())
            .headers(headers -> headers
            .frameOptions(frame -> frame.sameOrigin())
            )
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(restAuthErrorHandlers.entryPoint())
                .accessDeniedHandler(restAuthErrorHandlers.accessDeniedHandler())
            )
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> {
                if (realtimeProperties.isSockjsEnabled()) {
                    String sockJs = realtimeProperties.sockJsEndpoint();
                    auth.requestMatchers(sockJs, sockJs + "/**").permitAll();
                }
                auth
                .requestMatchers("/h2-console/**").permitAll()
                .requestMatchers("/api/v1/auth/**").permitAll()
                .requestMatchers("/api/v1/events/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/discovery/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                // Public read-only realtime endpoints, derived from raincheque.realtime.endpoint (validated at
                // startup). The native handshake is GET-only. The permit is registered even when realtime is
                // disabled; with no handler mapped the path returns 404. SockJS (which needs POST transports)
                // is only permitted when raincheque.realtime.sockjs-enabled=true.
                .requestMatchers(HttpMethod.GET, wsEndpoint, wsEndpoint + "/**").permitAll()
                .requestMatchers("/uploads/**").permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers("/actuator/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/payments/webhook/**").permitAll()
                .requestMatchers("/api/v1/payments/*/refund").hasAnyRole("ADMIN")
                .requestMatchers("/api/v1/payments/**").authenticated()
                // Event admin assignments: platform admins only.
                .requestMatchers("/api/v1/admin/events/*/admins", "/api/v1/admin/events/*/admins/**").hasRole("ADMIN")
                // Legacy unscoped check-in endpoint: ADMIN only. VENUE_ADMIN users check in through the
                // event-scoped scanner API, which verifies their event assignment.
                .requestMatchers("/api/v1/tickets/validate").hasRole("ADMIN")
                // Event-level access for the scanner API is checked in EventAdminAuthorisationService.
                .requestMatchers("/api/v1/admin/**").hasAnyRole("VENUE_ADMIN", "ADMIN")
                .anyRequest().authenticated();
            })
            .authenticationProvider(authenticationProvider())
            .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
        authProvider.setUserDetailsService(userDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager() {
        return new ProviderManager(authenticationProvider());
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(new ArrayList<>(corsProperties.getAllowedOrigins()));
        configuration.setAllowedMethods(ALLOWED_METHODS);
        configuration.setAllowedHeaders(ALLOWED_HEADERS);
        configuration.setExposedHeaders(EXPOSED_HEADERS);
        // The JWT travels in the Authorization header and the frontend never sets withCredentials,
        // so cookies/credentials are not needed cross-origin.
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
