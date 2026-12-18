package com.fintech.platform.identity.application.service;

import com.fintech.platform.identity.application.port.in.AuthUseCase.LoginCommand;
import com.fintech.platform.identity.application.port.in.AuthUseCase.LoginResult;
import com.fintech.platform.identity.application.port.in.AuthUseCase.TokenPair;
import com.fintech.platform.identity.application.port.out.RecoveryCodeStorePort;
import com.fintech.platform.identity.application.port.out.RefreshTokenStorePort;
import com.fintech.platform.identity.application.port.out.RefreshTokenStorePort.Status;
import com.fintech.platform.identity.application.port.out.RefreshTokenStorePort.StoredRefresh;
import com.fintech.platform.identity.application.port.out.TokenSignerPort;
import com.fintech.platform.identity.application.port.out.UserStorePort;
import com.fintech.platform.identity.application.port.out.UserStorePort.UserRecord;
import com.fintech.platform.identity.domain.exception.InvalidCredentialsException;
import com.fintech.platform.identity.domain.exception.InvalidTokenException;
import com.fintech.platform.identity.domain.exception.TokenReuseException;
import com.fintech.platform.identity.domain.model.Role;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-26T12:00:00Z");
    private static final String PASSWORD = "TestOnly-Password-2026!";

    @Mock
    private UserStorePort users;
    @Mock
    private RefreshTokenStorePort refreshTokens;
    @Mock
    private RecoveryCodeStorePort recoveryCodes;
    @Mock
    private TokenSignerPort signer;
    @Mock
    private TokenIssuer issuer;

    private AuthService service;
    private final PasswordEncoder encoder = new BCryptPasswordEncoder();
    private final UUID userId = UUID.randomUUID();
    private final UUID familyId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new AuthService(users, refreshTokens, recoveryCodes, signer, issuer,
                encoder, Clock.fixed(NOW, ZoneOffset.UTC), new SimpleMeterRegistry());
    }

    private UserRecord user(boolean mfaEnabled) {
        return new UserRecord(userId, "alice", "alice@example.com", encoder.encode(PASSWORD),
                Set.of(Role.USER), mfaEnabled, null);
    }

    @Test
    void loginWithoutMfaReturnsTokens() {
        when(users.findByUsername("alice")).thenReturn(Optional.of(user(false)));
        when(issuer.issueForNewSession(any())).thenReturn(new TokenPair("access", "refresh", 600));

        LoginResult result = service.login(new LoginCommand("Alice", PASSWORD));

        assertThat(result.mfaRequired()).isFalse();
        assertThat(result.tokens().accessToken()).isEqualTo("access");
    }

    @Test
    void loginWithMfaEnabledReturnsChallengeNotTokens() {
        when(users.findByUsername("alice")).thenReturn(Optional.of(user(true)));
        when(issuer.issueMfaPendingToken(any())).thenReturn("mfa-token");

        LoginResult result = service.login(new LoginCommand("alice", PASSWORD));

        assertThat(result.mfaRequired()).isTrue();
        assertThat(result.mfaToken()).isEqualTo("mfa-token");
        verify(issuer, never()).issueForNewSession(any());
    }

    @Test
    void unknownUserAndBadPasswordAreIndistinguishable() {
        when(users.findByUsername("ghost")).thenReturn(Optional.empty());
        when(users.findByUsername("alice")).thenReturn(Optional.of(user(false)));

        assertThatThrownBy(() -> service.login(new LoginCommand("ghost", PASSWORD)))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid credentials");
        assertThatThrownBy(() -> service.login(new LoginCommand("alice", "wrong-password")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid credentials");
    }

    @Test
    void refreshRotatesWithinTheSameFamily() {
        UUID oldTokenId = UUID.randomUUID();
        UUID newTokenId = UUID.randomUUID();
        when(refreshTokens.findByHash(TokenIssuer.sha256Hex("old-refresh")))
                .thenReturn(Optional.of(new StoredRefresh(oldTokenId, familyId, userId,
                        Status.ACTIVE, NOW.plusSeconds(3600))));
        when(users.findById(userId)).thenReturn(Optional.of(user(false)));
        when(issuer.issueForFamily(any(), any()))
                .thenReturn(new TokenPair("new-access", "new-refresh", 600));
        when(refreshTokens.findByHash(TokenIssuer.sha256Hex("new-refresh")))
                .thenReturn(Optional.of(new StoredRefresh(newTokenId, familyId, userId,
                        Status.ACTIVE, NOW.plusSeconds(3600))));

        TokenPair pair = service.refresh("old-refresh");

        assertThat(pair.refreshToken()).isEqualTo("new-refresh");
        verify(issuer).issueForFamily(any(), org.mockito.ArgumentMatchers.eq(familyId));
        verify(refreshTokens).markRotated(oldTokenId, newTokenId, NOW);
    }

    @Test
    void replayingRotatedTokenRevokesEntireFamily() {
        when(refreshTokens.findByHash(any()))
                .thenReturn(Optional.of(new StoredRefresh(UUID.randomUUID(), familyId, userId,
                        Status.ROTATED, NOW.plusSeconds(3600))));

        assertThatThrownBy(() -> service.refresh("stolen-refresh"))
                .isInstanceOf(TokenReuseException.class);

        verify(refreshTokens).revokeFamily(familyId, NOW);
        verify(issuer, never()).issueForFamily(any(), any());
    }

    @Test
    void expiredRefreshFailsWithoutRevokingTheFamily() {
        when(refreshTokens.findByHash(any()))
                .thenReturn(Optional.of(new StoredRefresh(UUID.randomUUID(), familyId, userId,
                        Status.ACTIVE, NOW.minusSeconds(1))));

        assertThatThrownBy(() -> service.refresh("expired"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("expired");

        verify(refreshTokens, never()).revokeFamily(any(), any());
    }

    @Test
    void unknownRefreshTokenIsRejected() {
        when(refreshTokens.findByHash(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.refresh("nonexistent"))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void logoutRevokesTheFamily() {
        when(refreshTokens.findByHash(any()))
                .thenReturn(Optional.of(new StoredRefresh(UUID.randomUUID(), familyId, userId,
                        Status.ACTIVE, NOW.plusSeconds(3600))));

        service.logout("some-refresh");

        verify(refreshTokens).revokeFamily(familyId, NOW);
    }
}
