package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.request.LoanApplyRequest;
import org.example.fintech.dto.request.PayEmiRequest;
import org.example.fintech.dto.response.EmiScheduleEntryResponse;
import org.example.fintech.dto.response.LoanResponse;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.Account;
import org.example.fintech.model.Loan;
import org.example.fintech.model.LoanPayment;
import org.example.fintech.model.TransactionRecord;
import org.example.fintech.model.User;
import org.example.fintech.model.enums.AccountStatus;
import org.example.fintech.model.enums.AuditAction;
import org.example.fintech.model.enums.LoanStatus;
import org.example.fintech.model.enums.TransactionStatus;
import org.example.fintech.model.enums.TransactionType;
import org.example.fintech.repository.AccountRepository;
import org.example.fintech.repository.LoanPaymentRepository;
import org.example.fintech.repository.LoanRepository;
import org.example.fintech.repository.TransactionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Auto-approved demo loan product with standard amortisation. Disbursement and
 * every EMI are real ledger movements against the {@value #SYSTEM_LOAN_ACCOUNT}
 * suspense account.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoanService {

    /** Double-entry counterparty for loan disbursements and EMI repayments. */
    public static final String SYSTEM_LOAN_ACCOUNT = "SYS-LOAN-USD";
    private static final int MAX_ACTIVE_LOANS = 3;

    private final LoanRepository loanRepository;
    private final LoanPaymentRepository loanPaymentRepository;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final UserService userService;
    private final LedgerService ledgerService;
    private final AuditService auditService;

    @Value("${app.loan.annual-rate-pct:12.0}")
    private BigDecimal productAnnualRatePct;

    @Transactional
    public LoanResponse apply(String username, LoanApplyRequest request) {
        User user = userService.requireByUsername(username);
        Account target = accountRepository.findByAccountNumber(request.accountNumber())
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        requireOwnership(target, user);
        if (target.getStatus() != AccountStatus.ACTIVE) {
            throw ApiException.unprocessable("Account is not active");
        }
        long active = loanRepository.countByUserIdAndStatus(user.getId(), LoanStatus.ACTIVE);
        if (active >= MAX_ACTIVE_LOANS) {
            throw ApiException.unprocessable("Active loan limit reached (" + MAX_ACTIVE_LOANS + ")");
        }

        BigDecimal principal = request.principal();
        BigDecimal emi = calculateEmi(principal, productAnnualRatePct, request.termMonths());

        Loan loan = loanRepository.save(Loan.builder()
                .user(user)
                .account(target)
                .principal(principal)
                .annualRatePct(productAnnualRatePct)
                .termMonths(request.termMonths())
                .monthlyEmi(emi)
                .outstanding(principal)
                .paidMonths(0)
                .status(LoanStatus.ACTIVE)
                .purpose(request.purpose())
                .build());

        // Disburse: system loan account -> customer account (auto-approved demo product)
        LockedPair pair = lockPair(target.getId(), requireSystemLoanAccountId());
        Account lockedTarget = pair.get(target.getId());
        Account systemLoan = pair.other(target.getId());
        TransactionRecord txn = saveTransaction(TransactionType.LOAN_DISBURSEMENT, systemLoan, lockedTarget,
                principal, "Loan disbursement #" + loan.getId());
        ledgerService.post(txn.getReference(), "Loan disbursement", systemLoan, lockedTarget, principal);

        auditService.record(username, AuditAction.LOAN_DISBURSED,
                "loan=" + loan.getId() + " principal=" + principal + " term=" + request.termMonths());
        log.info("loan disbursed user={} loan={} principal={} termMonths={} emi={} ref={}",
                username, loan.getId(), principal, request.termMonths(), emi, txn.getReference());
        return LoanResponse.from(loan);
    }

    /** Convenience for callers that debit the disbursement account. */
    @Transactional
    public LoanResponse payEmi(String username, Long loanId) {
        return payEmi(username, loanId, PayEmiRequest.defaults());
    }

    @Transactional
    public LoanResponse payEmi(String username, Long loanId, PayEmiRequest request) {
        User user = userService.requireByUsername(username);
        // Lock the loan first so two concurrent EMI payments cannot both read the same state.
        Loan loan = loanRepository.findByIdForUpdate(loanId)
                .orElseThrow(() -> ApiException.notFound("Loan not found"));
        if (!loan.getUser().getId().equals(user.getId())) {
            log.warn("cross-user loan access denied user={} loan={}", username, loanId);
            throw ApiException.forbidden("Not your loan");
        }
        if (loan.getStatus() != LoanStatus.ACTIVE) {
            throw ApiException.unprocessable("Loan is not active");
        }

        Long sourceId = resolveSourceAccountId(user, loan, request);
        LockedPair pair = lockPair(sourceId, requireSystemLoanAccountId());
        Account source = pair.get(sourceId);
        Account systemLoan = pair.other(sourceId);
        if (source.getStatus() != AccountStatus.ACTIVE) {
            throw ApiException.unprocessable("Source account is not active");
        }

        int installmentNo = loan.getPaidMonths() + 1;
        boolean lastInstallment = installmentNo >= loan.getTermMonths();
        BigDecimal interest = loan.getOutstanding().multiply(monthlyRate(loan)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal principalComponent = loan.getMonthlyEmi().subtract(interest);
        if (lastInstallment || principalComponent.compareTo(loan.getOutstanding()) > 0) {
            principalComponent = loan.getOutstanding(); // final instalment clears the balance exactly
        }
        BigDecimal payment = principalComponent.add(interest);

        if (source.getBalance().compareTo(payment) < 0) {
            log.warn("emi rejected: insufficient funds user={} loan={} required={} balance={}",
                    username, loanId, payment, source.getBalance());
            throw ApiException.unprocessable("Insufficient funds for EMI payment of " + payment);
        }

        TransactionRecord txn = saveTransaction(TransactionType.LOAN_EMI, source, systemLoan,
                payment, "EMI #" + installmentNo + " for loan " + loan.getId());
        ledgerService.post(txn.getReference(), "Loan EMI payment", source, systemLoan, payment);

        loan.setOutstanding(loan.getOutstanding().subtract(principalComponent));
        loan.setPaidMonths(installmentNo);
        if (loan.getOutstanding().signum() <= 0) {
            loan.setStatus(LoanStatus.CLOSED);
        }

        loanPaymentRepository.save(LoanPayment.builder()
                .loan(loan)
                .installmentNo(installmentNo)
                .amount(payment)
                .principalComponent(principalComponent)
                .interestComponent(interest)
                .transactionReference(txn.getReference())
                .build());

        auditService.record(username, AuditAction.LOAN_EMI_PAID,
                "loan=" + loan.getId() + " installment=" + installmentNo + " amount=" + payment);
        log.info("emi paid user={} loan={} installment={}/{} amount={} outstanding={} status={} ref={}",
                username, loanId, installmentNo, loan.getTermMonths(), payment, loan.getOutstanding(),
                loan.getStatus(), txn.getReference());
        return LoanResponse.from(loan);
    }

    @Transactional(readOnly = true)
    public List<LoanResponse> myLoans(String username) {
        User user = userService.requireByUsername(username);
        return loanRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(LoanResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<EmiScheduleEntryResponse> schedule(String username, Long loanId) {
        User user = userService.requireByUsername(username);
        Loan loan = loanRepository.findById(loanId)
                .orElseThrow(() -> ApiException.notFound("Loan not found"));
        if (!loan.getUser().getId().equals(user.getId())) {
            throw ApiException.forbidden("Not your loan");
        }
        return buildSchedule(loan);
    }

    /** Standard amortization: EMI = P * r * (1+r)^n / ((1+r)^n - 1). */
    public static BigDecimal calculateEmi(BigDecimal principal, BigDecimal annualRatePct, int termMonths) {
        BigDecimal r = annualRatePct.divide(BigDecimal.valueOf(1200), 10, RoundingMode.HALF_UP);
        if (r.signum() == 0) {
            return principal.divide(BigDecimal.valueOf(termMonths), 2, RoundingMode.HALF_UP);
        }
        BigDecimal compounded = BigDecimal.ONE.add(r).pow(termMonths);
        return principal.multiply(r).multiply(compounded)
                .divide(compounded.subtract(BigDecimal.ONE), 2, RoundingMode.HALF_UP);
    }

    private List<EmiScheduleEntryResponse> buildSchedule(Loan loan) {
        List<EmiScheduleEntryResponse> schedule = new ArrayList<>();
        BigDecimal monthlyRate = monthlyRate(loan);
        BigDecimal balance = loan.getPrincipal();
        for (int i = 1; i <= loan.getTermMonths() && balance.signum() > 0; i++) {
            BigDecimal interest = balance.multiply(monthlyRate).setScale(2, RoundingMode.HALF_UP);
            BigDecimal principalComponent = loan.getMonthlyEmi().subtract(interest);
            if (principalComponent.compareTo(balance) > 0 || i == loan.getTermMonths()) {
                principalComponent = balance;
            }
            BigDecimal payment = principalComponent.add(interest);
            balance = balance.subtract(principalComponent);
            schedule.add(new EmiScheduleEntryResponse(i, payment, principalComponent, interest,
                    balance, i <= loan.getPaidMonths()));
        }
        return schedule;
    }

    // --- helpers ---

    private static BigDecimal monthlyRate(Loan loan) {
        return loan.getAnnualRatePct().divide(BigDecimal.valueOf(1200), 10, RoundingMode.HALF_UP);
    }

    private Long resolveSourceAccountId(User user, Loan loan, PayEmiRequest request) {
        if (request == null || request.sourceAccountNumber() == null || request.sourceAccountNumber().isBlank()) {
            return loan.getAccount().getId();
        }
        Account source = accountRepository.findByAccountNumber(request.sourceAccountNumber())
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        requireOwnership(source, user);
        return source.getId();
    }

    private void requireOwnership(Account account, User user) {
        if (!account.isOwnedBy(user)) {
            log.warn("cross-user account access denied user={} account={}", user.getUsername(), account.getAccountNumber());
            throw ApiException.forbidden("Not your account");
        }
    }

    private Long requireSystemLoanAccountId() {
        return accountRepository.findIdByAccountNumber(SYSTEM_LOAN_ACCOUNT)
                .orElseThrow(() -> new IllegalStateException("System loan account missing"));
    }

    /** Locks both rows in ascending id order so concurrent loan operations cannot deadlock. */
    private LockedPair lockPair(Long firstId, Long secondId) {
        Account low = accountRepository.findByIdForUpdate(Math.min(firstId, secondId))
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        Account high = accountRepository.findByIdForUpdate(Math.max(firstId, secondId))
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        return new LockedPair(low, high);
    }

    private record LockedPair(Account low, Account high) {
        Account get(Long id) {
            return low.getId().equals(id) ? low : high;
        }

        Account other(Long id) {
            return low.getId().equals(id) ? high : low;
        }
    }

    private TransactionRecord saveTransaction(TransactionType type, Account source, Account destination,
                                              BigDecimal amount, String description) {
        return transactionRepository.save(TransactionRecord.builder()
                .reference(UUID.randomUUID().toString())
                .type(type)
                .status(TransactionStatus.COMPLETED)
                .sourceAccount(source)
                .destinationAccount(destination)
                .amount(amount)
                .currency(source.getCurrency())
                .description(description)
                .build());
    }
}
