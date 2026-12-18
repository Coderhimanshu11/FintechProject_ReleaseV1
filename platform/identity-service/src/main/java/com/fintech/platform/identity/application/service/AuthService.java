package com.fintech.platform.identity.application.service;

import com.fintech.platform.identity.application.port.in.AuthUseCase;
import com.fintech.platform.identity.application.port.in.UserQueries;
import com.fintech.platform.identity.application.port.out.RecoveryCodeStorePort;
import com.fintech.platform.identity.application.port.out.RefreshTokenStorePort;
import com.fintech.platform.identity.application.port.out.RefreshTokenStorePort.Status;
import com.fintech.platform.identity.application.port.out.RefreshTokenStorePort.StoredRefresh;
import com.fintech.platform.identity.application.port.out.TokenSignerPort;
import com.fintech.platform.identity.application.port.out.UserStorePort;
import com.fintech.platform.identity.application.port.out.UserStorePort.DuplicateUserException;
import com.fintech.platform.identity.application.port.out.UserStorePort.UserRecord;
import com.fintech.platform.identity.domain.crypto.Base32;
import com.fintech.platform.identity.domain.crypto.Totp;
import com.fintech.platform.identity.domain.exception.InvalidCredentialsException;
import com.fintech.platform.identity.domain.exception.InvalidTokenException;
import com.fintech.platform.identity.domain.exception.TokenReuseException;
import com.fintech.platform.identity.domain.exception.UserAlreadyExistsException;
import com.fintech.platform.identity.domain.model.Role;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Login, refresh rotation with reuse detection, MFA verification, logout.
 *
 * <p>Security notes: unknown-user and bad-password produce the same exception, and the
 * unknown-user path still burns a BCrypt comparison against a dummy hash so response
 * timing does not enumerate users. Refresh reuse (a ROTATED/REVOKED token presented
 * again) revokes the whole family before failing — theft kills the session for thief
 * and victim alike.
 */
@Service
public class AuthService implements AuthUseCase, UserQueries {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    /** BCrypt hash of a random string — burned on unknown-user logins for timing parity. */
    private static final String DUMMY_HASH =
            "$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5B0aH6WCsQxwXG0y1F0P0jHFBI4iC";

    private final UserStorePort users;
    private final RefreshTokenStorePort refreshTokens;
    private final RecoveryCodeStorePort recoveryCodes;
    private final TokenSignerPort signer;
    private final TokenIssuer issuer;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public AuthService(UserStorePort users, RefreshTokenStorePort refreshTokens,
                       RecoveryCodeStorePort recoveryCodes, TokenSignerPort signer,
                       TokenIssuer issuer, PasswordEncoder passwordEncoder, Clock clock,
                       MeterRegistry meterRegistry) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.recoveryCodes = recoveryCodes;
        this.signer = signer;
        this.issuer = issuer;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    @Override
    @Transactional
    public TokenPair register(RegisterCommand command) {
        try {
            UserRecord user = users.create(command.username().toLowerCase(),
                    command.email().toLowerCase(),
                    passwordEncoder.encode(command.password()), Set.of(Role.USER));
            return issuer.issueForNewSession(user);
        } catch (DuplicateUserException e) {
            throw new UserAlreadyExistsException(e.getMessage());
        }
    }

    @Override
    @Transactional
    public LoginResult login(LoginCommand command) {
        UserRecord user = users.findByUsername(command.username().toLowerCase()).orElse(null);
        String hash = user != null ? user.passwordHash() : DUMMY_HASH;
        boolean matches = passwordEncoder.matches(command.password(), hash);
        if (user == null || !matches) {
            meterRegistry.counter("auth_login_total", "outcome", "failure").increment();
            throw new InvalidCredentialsException();
        }
        if (user.mfaEnabled()) {
            meterRegistry.counter("auth_mfa_challenges_total").increment();
            return LoginResult.mfaChallenge(issuer.issueMfaPendingToken(user));
        }
        meterRegistry.counter("auth_login_total", "outcome", "success").increment();
        return LoginResult.success(issuer.issueForNewSession(user));
    }

    @Override
    @Transactional
    public TokenPair verifyMfa(String mfaToken, String code) {
        Map<String, Object> claims = signer.verifyAndGetClaims(mfaToken);
        if (!TokenIssuer.TOKEN_USE_MFA_PENDING.equals(claims.get(TokenIssuer.CLAIM_TOKEN_USE))) {
            throw new InvalidTokenException("Not an MFA pending token");
        }
        UUID userId = UUID.fromString(String.valueOf(claims.get("sub")));
        UserRecord user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);

        boolean valid = isTotpCode(code)
                ? Totp.verify(Base32.decode(user.totpSecret()), code, clock.instant())
                : recoveryCodes.consume(userId, TokenIssuer.sha256Hex(normalizeRecovery(code)));
        if (!valid) {
            meterRegistry.counter("auth_login_total", "outcome", "mfa_failure").increment();
            throw new InvalidCredentialsException();
        }
        meterRegistry.counter("auth_login_total", "outcome", "success").increment();
        return issuer.issueForNewSession(user);
    }

    @Override
    @Transactional
    public TokenPair refresh(String refreshToken) {
        StoredRefresh stored = refreshTokens.findByHash(TokenIssuer.sha256Hex(refreshToken))
                .orElseThrow(() -> new InvalidTokenException("Unknown refresh token"));

        if (stored.status() != Status.ACTIVE) {
            // Rotation ledger says this token was already spent: someone is replaying.
            refreshTokens.revokeFamily(stored.familyId(), clock.instant());
            meterRegistry.counter("auth_token_reuse_detected_total").increment();
            log.warn("Refresh token reuse detected for user {} family {} — family revoked",
                    stored.userId(), stored.familyId());
            throw new TokenReuseException();
        }
        if (stored.expiresAt().isBefore(clock.instant())) {
            throw new InvalidTokenException("Refresh token expired");
        }
        UserRecord user = users.findById(stored.userId())
                .orElseThrow(() -> new InvalidTokenException("User no longer exists"));

        TokenPair pair = issuer.issueForFamily(user, stored.familyId());
        refreshTokens.markRotated(stored.id(),
                refreshTokens.findByHash(TokenIssuer.sha256Hex(pair.refreshToken()))
                        .map(StoredRefresh::id).orElse(null),
                clock.instant());
        meterRegistry.counter("auth_refresh_total", "outcome", "success").increment();
        return pair;
    }

    @Override
    @Transactional
    public void logout(String refreshToken) {
        refreshTokens.findByHash(TokenIssuer.sha256Hex(refreshToken))
                .ifPresent(stored -> refreshTokens.revokeFamily(stored.familyId(), clock.instant()));
    }

    @Override
    @Transactional(readOnly = true)
    public MeView me(UUID userId) {
        UserRecord user = users.findById(userId)
                .orElseThrow(() -> new InvalidTokenException("User no longer exists"));
        return new MeView(user.id(), user.username(), user.email(), user.roles(),
                user.mfaEnabled());
    }

    private static boolean isTotpCode(String code) {
        return code != null && code.length() == Totp.DIGITS && code.chars().allMatch(Character::isDigit);
    }

    private static String normalizeRecovery(String code) {
        return code == null ? "" : code.trim().toUpperCase();
    }
}
