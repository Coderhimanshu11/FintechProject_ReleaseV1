package com.fintech.platform.credit.application.port.in;

import java.util.UUID;

public interface RepayLoanUseCase {

    RepaymentResult repay(RepayCommand command);

    record RepayCommand(String idempotencyKey, UUID loanId, UUID sourceAccountId,
                        long amountMinor, String requestedBy) {
    }

    record RepaymentResult(UUID loanId, int installmentSequenceNo, long appliedMinor,
                           long remainingOnInstallmentMinor, long outstandingPrincipalMinor,
                           boolean loanClosed, boolean replayed) {
    }
}
