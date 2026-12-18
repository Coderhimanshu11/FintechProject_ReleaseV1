package com.fintech.platform.credit.adapter.in.rest;

import com.fintech.platform.credit.application.port.in.ApplicationView;
import com.fintech.platform.credit.application.port.in.InstallmentView;
import com.fintech.platform.credit.application.port.in.LoanView;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

final class CreditDtos {

    private CreditDtos() {
    }

    record ApplyRequest(
            @NotNull UUID customerId,
            @Positive long principalMinor,
            @NotBlank @Size(min = 3, max = 3) String currency,
            @Min(1) int termMonths) {
    }

    record DisburseRequest(@NotNull UUID disbursementAccountId) {
    }

    record RepayRequest(
            @NotNull UUID sourceAccountId,
            @Positive long amountMinor) {
    }

    record ApplicationResponse(UUID id, UUID customerId, long principalMinor, String currency,
                               int termMonths, int annualRateBp, long proposedEmiMinor,
                               String status, String decisionReasonCode, String decisionReason,
                               UUID loanId, Instant createdAt) {

        static ApplicationResponse from(ApplicationView view) {
            return new ApplicationResponse(view.id(), view.customerId(), view.principalMinor(),
                    view.currency(), view.termMonths(), view.annualRateBp(),
                    view.proposedEmiMinor(), view.status().name(), view.decisionReasonCode(),
                    view.decisionReason(), view.loanId(), view.createdAt());
        }
    }

    record LoanResponse(UUID id, UUID applicationId, UUID customerId, long principalMinor,
                        String currency, int annualRateBp, int termMonths, long emiMinor,
                        long outstandingPrincipalMinor, String status, UUID ledgerEntryId,
                        Instant disbursedAt) {

        static LoanResponse from(LoanView view) {
            return new LoanResponse(view.id(), view.applicationId(), view.customerId(),
                    view.principalMinor(), view.currency(), view.annualRateBp(), view.termMonths(),
                    view.emiMinor(), view.outstandingPrincipalMinor(), view.status().name(),
                    view.ledgerEntryId(), view.disbursedAt());
        }
    }

    record InstallmentResponse(int sequenceNo, LocalDate dueDate, long principalMinor,
                               long interestMinor, long totalMinor, long paidMinor,
                               long outstandingMinor, String status) {

        static InstallmentResponse from(InstallmentView view) {
            return new InstallmentResponse(view.sequenceNo(), view.dueDate(), view.principalMinor(),
                    view.interestMinor(), view.totalMinor(), view.paidMinor(),
                    view.outstandingMinor(), view.status().name());
        }
    }

    /** Totals are included so a client never has to sum the schedule itself and risk disagreeing. */
    record ScheduleResponse(UUID loanId, List<InstallmentResponse> installments,
                            long totalPrincipalMinor, long totalInterestMinor, long totalMinor) {

        static ScheduleResponse from(UUID loanId, List<InstallmentView> views) {
            return new ScheduleResponse(loanId,
                    views.stream().map(InstallmentResponse::from).toList(),
                    views.stream().mapToLong(InstallmentView::principalMinor).sum(),
                    views.stream().mapToLong(InstallmentView::interestMinor).sum(),
                    views.stream().mapToLong(InstallmentView::totalMinor).sum());
        }
    }

    record RepaymentResponse(UUID loanId, int installmentSequenceNo, long appliedMinor,
                             long remainingOnInstallmentMinor, long outstandingPrincipalMinor,
                             boolean loanClosed) {
    }
}
