package com.fintech.platform.identity.application.port.out;

import com.fintech.platform.identity.domain.model.Role;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface UserStorePort {

    UserRecord create(String username, String email, String passwordHash, Set<Role> roles)
            throws DuplicateUserException;

    Optional<UserRecord> findByUsername(String username);

    Optional<UserRecord> findById(UUID userId);

    void setTotpSecret(UUID userId, String base32Secret);

    void enableMfa(UUID userId);

    record UserRecord(UUID id, String username, String email, String passwordHash,
                      Set<Role> roles, boolean mfaEnabled, String totpSecret) {
    }

    class DuplicateUserException extends RuntimeException {
        public DuplicateUserException(String detail) {
            super(detail);
        }
    }
}
