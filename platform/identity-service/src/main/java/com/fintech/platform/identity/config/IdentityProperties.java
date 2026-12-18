package com.fintech.platform.identity.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "identity")
public record IdentityProperties(
        String issuer,
        long accessTokenTtlSeconds,
        long refreshTokenTtlDays,
        long mfaTokenTtlSeconds,
        List<ServiceClient> clients
) {

    /** Internal service registered for client_credentials (design §4). */
    public record ServiceClient(String clientId, String secret, String scopes) {
    }
}
