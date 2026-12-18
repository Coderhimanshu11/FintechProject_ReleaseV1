package com.fintech.platform.identity.application.port.in;

import java.util.List;
import java.util.UUID;

public interface MfaUseCase {

    /** Returns the secret + recovery codes exactly once; only hashes are stored. */
    EnrollResult enrollTotp(UUID userId);

    void activateTotp(UUID userId, String code);

    record EnrollResult(String secret, String otpauthUri, List<String> recoveryCodes) {
    }
}
