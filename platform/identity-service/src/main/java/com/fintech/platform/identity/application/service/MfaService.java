package com.fintech.platform.identity.application.service;

import com.fintech.platform.identity.application.port.in.MfaUseCase;
import com.fintech.platform.identity.application.port.out.RecoveryCodeStorePort;
import com.fintech.platform.identity.application.port.out.UserStorePort;
import com.fintech.platform.identity.application.port.out.UserStorePort.UserRecord;
import com.fintech.platform.identity.domain.crypto.Base32;
import com.fintech.platform.identity.domain.crypto.Totp;
import com.fintech.platform.identity.domain.exception.InvalidCredentialsException;
import com.fintech.platform.identity.domain.exception.MfaException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * TOTP enrollment: secret + recovery codes are returned exactly once; storage keeps
 * only the Base32 secret (KMS-encrypted in production — documented gap) and code
 * hashes. MFA arms only after the user proves possession with a first valid code.
 *
 * <p>Production debt (design §23): enrollment changes should demand fresh re-auth,
 * not just a bearer token.
 */
@Service
public class MfaService implements MfaUseCase {

    private static final String ISSUER_LABEL = "FinTechPlatform";
    private static final int SECRET_BYTES = 20;
    private static final int RECOVERY_CODE_COUNT = 8;
    private static final String RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final UserStorePort users;
    private final RecoveryCodeStorePort recoveryCodes;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public MfaService(UserStorePort users, RecoveryCodeStorePort recoveryCodes, Clock clock) {
        this.users = users;
        this.recoveryCodes = recoveryCodes;
        this.clock = clock;
    }

    @Override
    @Transactional
    public EnrollResult enrollTotp(UUID userId) {
        UserRecord user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (user.mfaEnabled()) {
            throw new MfaException("MFA already enabled");
        }
        byte[] secretBytes = new byte[SECRET_BYTES];
        secureRandom.nextBytes(secretBytes);
        String secret = Base32.encode(secretBytes);

        List<String> codes = generateRecoveryCodes();
        recoveryCodes.replaceAll(userId, codes.stream().map(TokenIssuer::sha256Hex).toList());
        users.setTotpSecret(userId, secret);

        String uri = "otpauth://totp/%s:%s?secret=%s&issuer=%s&digits=%d&period=%d".formatted(
                ISSUER_LABEL, URLEncoder.encode(user.username(), StandardCharsets.UTF_8),
                secret, ISSUER_LABEL, Totp.DIGITS, Totp.STEP_SECONDS);
        return new EnrollResult(secret, uri, codes);
    }

    @Override
    @Transactional
    public void activateTotp(UUID userId, String code) {
        UserRecord user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (user.totpSecret() == null) {
            throw new MfaException("TOTP not enrolled");
        }
        if (!Totp.verify(Base32.decode(user.totpSecret()), code, clock.instant())) {
            throw new InvalidCredentialsException();
        }
        users.enableMfa(userId);
    }

    private List<String> generateRecoveryCodes() {
        List<String> codes = new ArrayList<>(RECOVERY_CODE_COUNT);
        for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
            StringBuilder sb = new StringBuilder(9);
            for (int j = 0; j < 8; j++) {
                if (j == 4) {
                    sb.append('-');
                }
                sb.append(RECOVERY_ALPHABET.charAt(secureRandom.nextInt(RECOVERY_ALPHABET.length())));
            }
            codes.add(sb.toString());
        }
        return codes;
    }
}
