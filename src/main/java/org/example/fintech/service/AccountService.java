package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.request.CreateAccountRequest;
import org.example.fintech.dto.response.AccountResponse;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.Account;
import org.example.fintech.model.User;
import org.example.fintech.model.enums.AccountStatus;
import org.example.fintech.model.enums.AccountType;
import org.example.fintech.model.enums.AuditAction;
import org.example.fintech.repository.AccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AccountService {

    public static final String DEFAULT_CURRENCY = "USD";
    private static final int MAX_ACCOUNTS_PER_USER = 5;
    private static final int NUMBER_GENERATION_ATTEMPTS = 10;

    private final AccountRepository accountRepository;
    private final UserService userService;
    private final AuditService auditService;
    private final SecureRandom random = new SecureRandom();

    /** Opens the default savings account during registration. */
    @Transactional
    public Account createDefaultAccount(User owner) {
        return persist(owner, AccountType.SAVINGS, DEFAULT_CURRENCY, "Primary");
    }

    /** {@code POST /accounts}: opens an additional account of the requested type. */
    @Transactional
    public AccountResponse openAccount(String username, CreateAccountRequest request) {
        User user = userService.requireByUsername(username);
        if (request.accountType() == AccountType.SYSTEM) {
            throw ApiException.badRequest("System accounts cannot be opened by customers");
        }
        String currency = request.currencyOrDefault(DEFAULT_CURRENCY);
        if (!DEFAULT_CURRENCY.equals(currency)) {
            throw ApiException.unprocessable("Only " + DEFAULT_CURRENCY + " accounts are supported at this time");
        }
        long open = accountRepository.countByOwnerIdAndStatusNot(user.getId(), AccountStatus.CLOSED);
        if (open >= MAX_ACCOUNTS_PER_USER) {
            throw ApiException.unprocessable("Account limit reached (" + MAX_ACCOUNTS_PER_USER + ")");
        }

        Account account = persist(user, request.accountType(), currency, request.nickname());
        auditService.record(username, AuditAction.ACCOUNT_OPENED,
                "account=" + account.getAccountNumber() + " type=" + account.getAccountType());
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getMyAccounts(String username) {
        User user = userService.requireByUsername(username);
        return accountRepository.findAllByOwnerIdOrderByIdAsc(user.getId()).stream()
                .map(AccountResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(String username, String accountNumber) {
        Account account = accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        if (!account.getOwner().getUsername().equals(username)) {
            log.warn("cross-user account access denied user={} account={}", username, accountNumber);
            throw ApiException.forbidden("Not your account");
        }
        return AccountResponse.from(account);
    }

    private Account persist(User owner, AccountType type, String currency, String nickname) {
        Account account = accountRepository.save(Account.builder()
                .accountNumber(generateAccountNumber())
                .owner(owner)
                .accountType(type)
                .nickname(nickname)
                .currency(currency)
                .balance(BigDecimal.ZERO)
                .status(AccountStatus.ACTIVE)
                .build());
        log.info("account opened user={} account={} type={} currency={}",
                owner.getUsername(), account.getAccountNumber(), type, currency);
        return account;
    }

    private String generateAccountNumber() {
        for (int attempt = 0; attempt < NUMBER_GENERATION_ATTEMPTS; attempt++) {
            String candidate = "AC" + (1_000_000_000L + random.nextLong(9_000_000_000L));
            if (!accountRepository.existsByAccountNumber(candidate)) {
                return candidate;
            }
        }
        log.error("account number generation exhausted {} attempts", NUMBER_GENERATION_ATTEMPTS);
        throw new IllegalStateException("Could not generate a unique account number");
    }
}
