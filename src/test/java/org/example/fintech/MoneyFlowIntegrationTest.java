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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.example.fintech.dto.response.AuthResponse;
import org.example.fintech.dto.request.RegisterRequest;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.enums.PostingDirection;
import org.example.fintech.repository.AccountRepository;
import org.example.fintech.repository.PostingRepository;
import org.example.fintech.service.AuthService;
import org.example.fintech.service.TransactionService;

@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MoneyFlowIntegrationTest {

    @Autowired
    private AuthService authService;
    @Autowired
    private TransactionService transactionService;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private PostingRepository postingRepository;

    private String aliceAccount;
    private String bobAccount;

    @BeforeAll
    void registerUsers() {
        AuthResponse alice = authService.register(
                new RegisterRequest("alice", "alice@example.com", "password123", "Alice Doe"));
        AuthResponse bob = authService.register(
                new RegisterRequest("bob", "bob@example.com", "password123", "Bob Roe"));
        aliceAccount = alice.defaultAccountNumber();
        bobAccount = bob.defaultAccountNumber();
    }

    @Test
    @Order(1)
    void depositIncreasesBalance() {
        transactionService.deposit("alice", aliceAccount, new BigDecimal("1000.00"), null, "dep-1");
        assertThat(balanceOf(aliceAccount)).isEqualByComparingTo("1000.00");
        assertThat(balanceOf(TransactionService.SYSTEM_CASH_ACCOUNT)).isEqualByComparingTo("-1000.00");
    }

    @Test
    @Order(2)
    void transferMovesMoneyBetweenAccounts() {
        var result = transactionService.transfer(
                "alice", aliceAccount, bobAccount, new BigDecimal("250.00"), "rent", "tx-1");
        assertThat(result.replay()).isFalse();
        assertThat(balanceOf(aliceAccount)).isEqualByComparingTo("750.00");
        assertThat(balanceOf(bobAccount)).isEqualByComparingTo("250.00");
    }

    @Test
    @Order(3)
    void repeatedIdempotencyKeyDoesNotDoubleSpend() {
        var replay = transactionService.transfer(
                "alice", aliceAccount, bobAccount, new BigDecimal("250.00"), "rent", "tx-1");
        assertThat(replay.replay()).isTrue();
        assertThat(balanceOf(aliceAccount)).isEqualByComparingTo("750.00");
        assertThat(balanceOf(bobAccount)).isEqualByComparingTo("250.00");
    }

    @Test
    @Order(4)
    void insufficientFundsIsRejected() {
        assertThatThrownBy(() -> transactionService.transfer(
                "alice", aliceAccount, bobAccount, new BigDecimal("999999.00"), null, null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Insufficient funds");
    }

    @Test
    @Order(5)
    void cannotTransferFromSomeoneElsesAccount() {
        assertThatThrownBy(() -> transactionService.transfer(
                "bob", aliceAccount, bobAccount, new BigDecimal("10.00"), null, null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Not your account");
    }

    @Test
    @Order(6)
    void ledgerStaysBalanced() {
        BigDecimal debits = sumPostings(PostingDirection.DEBIT);
        BigDecimal credits = sumPostings(PostingDirection.CREDIT);
        assertThat(debits).isEqualByComparingTo(credits);
    }

    private BigDecimal balanceOf(String accountNumber) {
        return accountRepository.findByAccountNumber(accountNumber).orElseThrow().getBalance();
    }

    private BigDecimal sumPostings(PostingDirection direction) {
        return postingRepository.findAll().stream()
                .filter(p -> p.getDirection() == direction)
                .map(p -> p.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
