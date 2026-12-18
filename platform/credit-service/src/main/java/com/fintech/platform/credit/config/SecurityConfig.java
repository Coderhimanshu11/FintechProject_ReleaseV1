package com.fintech.platform.credit.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Same posture as the other services: the resource-server chain activates with
 * {@code PLATFORM_SECURITY_ENABLED}, and local profiles otherwise run open on a private
 * network — a documented, deliberate development posture rather than an oversight.
 *
 * <p>{@code @EnableMethodSecurity} is what makes the {@code @PreAuthorize} on the
 * disbursement endpoint real. Without it the annotation is decoration, and an applicant
 * could release their own funds.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig {

    @Bean
    @ConditionalOnProperty(name = "credit.security.enabled", havingValue = "true")
    SecurityFilterChain securedChain(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/actuator/prometheus").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()));
        return http.build();
    }

    /**
     * Development posture: the filter chain permits every request, but method security is
     * global and would still reject the anonymous caller on {@code @PreAuthorize}
     * endpoints — a chain that says "open" and a method that says "denied" is an
     * incoherent configuration, and it surfaces as a confusing 403 on a stack nobody
     * secured yet.
     *
     * <p>So anonymous requests are granted the service scopes explicitly. This bean only
     * exists when {@code credit.security.enabled=false}; with security on, the real
     * resource-server chain above is the only one registered and these grants do not
     * exist anywhere in the context.
     */
    @Bean
    @ConditionalOnProperty(name = "credit.security.enabled", havingValue = "false",
            matchIfMissing = true)
    SecurityFilterChain openChain(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .anonymous(anonymous -> anonymous.authorities("SCOPE_credit.disburse",
                        "SCOPE_credit.batch", "ROLE_CREDIT_OFFICER"))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }
}
