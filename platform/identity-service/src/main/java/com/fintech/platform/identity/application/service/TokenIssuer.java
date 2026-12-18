package com.fintech.platform.identity.application.service;

import com.fintech.platform.identity.application.port.in.AuthUseCase.TokenPair;
import com.fintech.platform.identity.application.port.out.RefreshTokenStorePort;
import com.fintech.platform.identity.application.port.out.TokenSignerPort;
import com.fintech.platform.identity.application.port.out.UserStorePort.UserRecord;
import com.fintech.platform.identity.config.IdentityProperties;
import com.fintech.platform.identity.domain.model.Role;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

/**
 * Issues token pairs: a short-lived RS256 access JWT and an opaque refresh token
 * (32 random bytes; only its SHA-256 is persisted). One refresh family per login
 * session — rotation stays inside the family, revocation kills it wholesale.
 */
@Component
public class TokenIssuer {

    public static final String CLAIM_TOKEN_USE = "token_use";
    public static final String TOKEN_USE_ACCESS = "access";
    public static final String TOKEN_USE_CLIENT = "client";
    public static final String TOKEN_USE_MFA_PENDING = "mfa_pending";
    public static final String CLAIM_USERNAME = "preferred_username";
    public static final String CLAIM_ROLES = "roles";
    public static final String CLAIM_SCOPE = "scope";

    private final TokenSignerPort signer;
    private final RefreshTokenStorePort refreshTokens;
    private final IdentityProperties properties;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public TokenIssuer(TokenSignerPort signer, RefreshTokenStorePort refreshTokens,
                       IdentityProperties properties, Clock clock) {
        this.signer = signer;
        this.refreshTokens = refreshTokens;
        this.properties = properties;
        this.clock = clock;
    }

    public TokenPair issueForNewSession(UserRecord user) {
        return issue(user, UUID.randomUUID());
    }

    public TokenPair issueForFamily(UserRecord user, UUID familyId) {
        return issue(user, familyId);
    }

    public String issueMfaPendingToken(UserRecord user) {
        return signer.sign(user.id().toString(),
                Map.of(CLAIM_TOKEN_USE, TOKEN_USE_MFA_PENDING,
                        CLAIM_USERNAME, user.username()),
                Duration.ofSeconds(properties.mfaTokenTtlSeconds()));
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private TokenPair issue(UserRecord user, UUID familyId) {
        long ttlSeconds = properties.accessTokenTtlSeconds();
        String access = signer.sign(user.id().toString(),
                Map.of(CLAIM_TOKEN_USE, TOKEN_USE_ACCESS,
                        CLAIM_USERNAME, user.username(),
                        CLAIM_ROLES, user.roles().stream().map(Role::name).toList()),
                Duration.ofSeconds(ttlSeconds));

        byte[] raw = new byte[32];
        secureRandom.nextBytes(raw);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        refreshTokens.insert(familyId, user.id(), sha256Hex(refresh),
                clock.instant().plus(Duration.ofDays(properties.refreshTokenTtlDays())));
        return new TokenPair(access, refresh, ttlSeconds);
    }
}
