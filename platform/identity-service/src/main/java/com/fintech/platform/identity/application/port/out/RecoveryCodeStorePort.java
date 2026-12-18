package com.fintech.platform.identity.application.port.out;

import java.util.List;
import java.util.UUID;

public interface RecoveryCodeStorePort {

    void replaceAll(UUID userId, List<String> codeHashes);

    /** Atomically burns the code (CAS on used=false); returns whether it was valid. */
    boolean consume(UUID userId, String codeHash);
}
