package com.fintech.platform.credit.adapter.in.rest;

import com.fintech.platform.credit.adapter.in.rest.CreditDtos.ApplicationResponse;
import com.fintech.platform.credit.adapter.in.rest.CreditDtos.ApplyRequest;
import com.fintech.platform.credit.adapter.in.rest.CreditDtos.DisburseRequest;
import com.fintech.platform.credit.adapter.in.rest.CreditDtos.LoanResponse;
import com.fintech.platform.credit.adapter.in.rest.CreditDtos.RepayRequest;
import com.fintech.platform.credit.adapter.in.rest.CreditDtos.RepaymentResponse;
import com.fintech.platform.credit.adapter.in.rest.CreditDtos.ScheduleResponse;
import com.fintech.platform.credit.application.port.in.ApplyForLoanUseCase;
import com.fintech.platform.credit.application.port.in.ApplyForLoanUseCase.ApplicationResult;
import com.fintech.platform.credit.application.port.in.ApplyForLoanUseCase.ApplyCommand;
import com.fintech.platform.credit.application.port.in.CreditQueries;
import com.fintech.platform.credit.application.port.in.DisburseLoanUseCase;
import com.fintech.platform.credit.application.port.in.DisburseLoanUseCase.DisburseCommand;
import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.application.port.in.RepayLoanUseCase;
import com.fintech.platform.credit.application.port.in.RepayLoanUseCase.RepayCommand;
import com.fintech.platform.credit.application.port.in.RepayLoanUseCase.RepaymentResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * HTTP edge. Thin by design: it validates, maps, and chooses a status code. Every
 * business rule lives behind a use-case port, so the same logic is reachable from a
 * consumer or a batch job without going through a controller.
 */
@RestController
@RequestMapping("/v1")
class CreditController {

    private final ApplyForLoanUseCase applyForLoan;
    private final DisburseLoanUseCase disburseLoan;
    private final RepayLoanUseCase repayLoan;
    private final CreditQueries queries;

    CreditController(ApplyForLoanUseCase applyForLoan, DisburseLoanUseCase disburseLoan,
                     RepayLoanUseCase repayLoan, CreditQueries queries) {
        this.applyForLoan = applyForLoan;
        this.disburseLoan = disburseLoan;
        this.repayLoan = repayLoan;
        this.queries = queries;
    }

    @PostMapping("/loan-applications")
    ResponseEntity<ApplicationResponse> apply(
            @RequestHeader("Idempotency-Key") @NotBlank String idempotencyKey,
            @Valid @RequestBody ApplyRequest request,
            @AuthenticationPrincipal Jwt caller) {

        ApplicationResult result = applyForLoan.apply(new ApplyCommand(idempotencyKey,
                request.customerId(), request.principalMinor(), request.currency(),
                request.termMonths(), subject(caller)));

        // 200 for a replay, 201 for a first submission: a retry did not create anything,
        // and telling the client otherwise makes idempotency invisible to it.
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .body(ApplicationResponse.from(result.application()));
    }

    @GetMapping("/loan-applications/{id}")
    ApplicationResponse getApplication(@PathVariable UUID id) {
        return ApplicationResponse.from(queries.application(id));
    }

    /**
     * Disbursement is an operator action, not a customer one: the applicant must never be
     * able to release their own funds.
     */
    @PostMapping("/loan-applications/{id}/disburse")
    @PreAuthorize("hasAuthority('SCOPE_credit.disburse') or hasRole('CREDIT_OFFICER')")
    LoanResponse disburse(@PathVariable UUID id, @Valid @RequestBody DisburseRequest request,
                          @AuthenticationPrincipal Jwt caller) {
        LoanView loan = disburseLoan.disburse(new DisburseCommand(id,
                request.disbursementAccountId(), subject(caller)));
        return LoanResponse.from(loan);
    }

    @GetMapping("/loans/{id}")
    LoanResponse getLoan(@PathVariable UUID id) {
        return LoanResponse.from(queries.loan(id));
    }

    @GetMapping("/loans")
    List<LoanResponse> listLoans(@org.springframework.web.bind.annotation.RequestParam UUID customerId) {
        return queries.loansForCustomer(customerId).stream().map(LoanResponse::from).toList();
    }

    @GetMapping("/loans/{id}/schedule")
    ScheduleResponse getSchedule(@PathVariable UUID id) {
        return ScheduleResponse.from(id, queries.schedule(id));
    }

    @PostMapping("/loans/{id}/repayments")
    RepaymentResponse repay(@PathVariable UUID id,
                            @RequestHeader("Idempotency-Key") @NotBlank String idempotencyKey,
                            @Valid @RequestBody RepayRequest request,
                            @AuthenticationPrincipal Jwt caller) {
        RepaymentResult result = repayLoan.repay(new RepayCommand(idempotencyKey, id,
                request.sourceAccountId(), request.amountMinor(), subject(caller)));
        return new RepaymentResponse(result.loanId(), result.installmentSequenceNo(),
                result.appliedMinor(), result.remainingOnInstallmentMinor(),
                result.outstandingPrincipalMinor(), result.loanClosed());
    }

    /** The caller's identity comes from the token, never from the request body. */
    private static String subject(Jwt caller) {
        return caller != null ? caller.getSubject() : "anonymous";
    }
}
