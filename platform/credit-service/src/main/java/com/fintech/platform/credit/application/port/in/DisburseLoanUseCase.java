package com.fintech.platform.credit.application.port.in;

import java.util.UUID;

public interface DisburseLoanUseCase {

    LoanView disburse(DisburseCommand command);

    record DisburseCommand(UUID applicationId, UUID disbursementAccountId, String requestedBy) {
    }
}
