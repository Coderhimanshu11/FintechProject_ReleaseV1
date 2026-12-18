package org.example.fintech;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.assertThat;
import org.example.fintech.dto.request.LoanApplyRequest;
import org.example.fintech.dto.response.LoanResponse;
import org.example.fintech.dto.request.RegisterRequest;
import org.example.fintech.model.enums.LoanStatus;
import org.example.fintech.repository.AccountRepository;
import org.example.fintech.service.AuthService;
import org.example.fintech.service.LoanService;
import org.example.fintech.service.TransactionService;

@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LoanFlowIntegrationTest {

    @Autowired
    private AuthService authService;
    @Autowired
    private LoanService loanService;
    @Autowired
    private TransactionService transactionService;
    @Autowired
    private AccountRepository accountRepository;

    private String account;
    private Long loanId;

    @BeforeAll
    void register() {
        account = authService.register(
                        new RegisterRequest("carol", "carol@example.com", "password123", "Carol Poe"))
                .defaultAccountNumber();
    }

    @Test
    @Order(1)
    void emiFormulaMatchesKnownValue() {
        // 10,000 at 12% APR over 12 months -> 888.49 (standard amortization)
        BigDecimal emi = LoanService.calculateEmi(
                new BigDecimal("10000.00"), new BigDecimal("12.0"), 12);
        assertThat(emi).isEqualByComparingTo("888.49");
    }

    @Test
    @Order(2)
    void loanDisbursementCreditsAccount() {
        LoanResponse loan = loanService.apply("carol",
                new LoanApplyRequest(account, new BigDecimal("10000.00"), 12, "laptop"));
        loanId = loan.id();
        assertThat(loan.status()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(balance()).isEqualByComparingTo("10000.00");
    }

    @Test
    @Order(3)
    void emiPaymentReducesOutstandingAndBalance() {
        LoanResponse afterPayment = loanService.payEmi("carol", loanId);
        assertThat(afterPayment.paidMonths()).isEqualTo(1);
        // First installment: interest = 10000 * 1% = 100, principal = 788.49
        assertThat(afterPayment.outstanding()).isEqualByComparingTo("9211.51");
        assertThat(balance()).isEqualByComparingTo("9111.51");
    }

    @Test
    @Order(4)
    void scheduleCoversFullTermAndMarksPaid() {
        var schedule = loanService.schedule("carol", loanId);
        assertThat(schedule).hasSize(12);
        assertThat(schedule.get(0).paid()).isTrue();
        assertThat(schedule.get(1).paid()).isFalse();
        assertThat(schedule.get(11).remainingBalance()).isEqualByComparingTo("0.00");
    }

    private BigDecimal balance() {
        return accountRepository.findByAccountNumber(account).orElseThrow().getBalance();
    }
}
