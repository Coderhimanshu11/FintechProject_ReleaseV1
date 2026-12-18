package com.fintech.platform.identity.application.port.in;

import com.fintech.platform.identity.domain.model.Role;

import java.util.Set;
import java.util.UUID;

public interface UserQueries {

    MeView me(UUID userId);

    record MeView(UUID id, String username, String email, Set<Role> roles, boolean mfaEnabled) {
    }
}
