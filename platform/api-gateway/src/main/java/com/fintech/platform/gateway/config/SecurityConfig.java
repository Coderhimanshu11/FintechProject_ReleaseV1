package com.fintech.platform.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Edge authentication.
 *
 * <p>The gateway proves <em>who</em> the caller is. It does <strong>not</strong> decide
 * what they may do — fine-grained authorisation stays inside each service, so a bug or a
 * bypass here does not become platform-wide authorisation failure (design §13). That is
 * also why the JWT is forwarded intact rather than being translated into an
 * {@code X-User-Id} header: a header a service cannot verify is a header an attacker can
 * forge the moment anything else can reach that service.
 *
 * <p>Tokens are validated locally against identity-service's JWKS, so identity being down
 * stops new logins but never invalidates existing sessions.
 */
@Configuration
@EnableWebFluxSecurity
class SecurityConfig {

    /** Paths that must work without a token — including the one that issues tokens. */
    private static final String[] PUBLIC_PATHS = {
            "/api/v1/auth/**",
            "/api/v1/mfa/**",
            "/api/v1/.well-known/**",
            "/actuator/health/**",
            "/actuator/prometheus"
    };

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http,
                                                  CorsConfigurationSource corsSource,
                                                  ProblemAuthenticationHandlers problemHandlers) {
        return http
                // Without these, Spring Security writes a bare 401/403 with no body while
                // every service behind the gateway returns problem+json.
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(problemHandlers)
                        .accessDeniedHandler(problemHandlers))
                // No cookies are used; the API is token-based, so CSRF has no vector.
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .cors(cors -> cors.configurationSource(corsSource))
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .authorizeExchange(exchange -> exchange
                        .pathMatchers(org.springframework.http.HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers(PUBLIC_PATHS).permitAll()
                        // Belt and braces: /internal/** has no route either, so this is a
                        // second lock on service-to-service endpoints that must never be
                        // reachable from the edge.
                        .pathMatchers("/internal/**").denyAll()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
                // Applied here so all seven services inherit them without each shipping
                // its own slightly different set.
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.mode(
                                org.springframework.security.web.server.header
                                        .XFrameOptionsServerHttpHeadersWriter.Mode.DENY))
                        .referrerPolicy(referrer -> referrer.policy(
                                org.springframework.security.web.server.header
                                        .ReferrerPolicyServerHttpHeadersWriter.ReferrerPolicy
                                        .STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .hsts(hsts -> hsts.includeSubdomains(true).maxAge(java.time.Duration.ofDays(365))))
                .build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(GatewayProperties properties) {
        CorsConfiguration configuration = new CorsConfiguration();
        // Explicit origins, never "*": a wildcard with credentials is rejected by
        // browsers, and a wildcard without them still invites abuse.
        configuration.setAllowedOrigins(properties.cors().allowedOrigins());
        configuration.setAllowedMethods(properties.cors().allowedMethods());
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type",
                "Idempotency-Key", "traceparent"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(properties.cors().maxAgeSeconds());

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
