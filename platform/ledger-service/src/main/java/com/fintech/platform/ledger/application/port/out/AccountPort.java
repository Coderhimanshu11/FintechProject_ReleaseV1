package com.fintech.platform.ledger.application.port.out;

import com.fintech.platform.ledger.domain.model.LedgerAccount;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountPort {

    void save(LedgerAccount account);

    Optional<LedgerAccount> findById(UUID id);

    List<LedgerAccount> findAllByIds(Collection<UUID> ids);

    boolean accountNumberExists(String accountNumber);
}
