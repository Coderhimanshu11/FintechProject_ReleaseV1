package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.Account;
import org.example.fintech.model.Loan;
import org.example.fintech.model.TransactionRecord;
import org.example.fintech.model.User;
import org.example.fintech.repository.AccountRepository;
import org.example.fintech.repository.LoanRepository;
import org.example.fintech.repository.TransactionRepository;
import org.example.fintech.repository.UserRepository;

/**
 * Builds the per-user financial context injected into the assistant's system
 * prompt. Only data belonging to the authenticated user is included.
 */
@Component
@RequiredArgsConstructor
public class FinancialContextBuilder {

    private final UserRepository userRepository;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final LoanRepository loanRepository;

    @Transactional(readOnly = true)
    public String build(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("User not found"));
        StringBuilder sb = new StringBuilder();
        sb.append("Customer: ").append(user.getFullName())
                .append(" (username ").append(user.getUsername()).append(")\n");

        List<Account> accounts = accountRepository.findAllByOwnerIdOrderByIdAsc(user.getId());
        sb.append("\nAccounts:\n");
        for (Account account : accounts) {
            sb.append("- ").append(account.getAccountNumber())
                    .append(": balance ").append(account.getBalance().toPlainString())
                    .append(' ').append(account.getCurrency())
                    .append(" (").append(account.getStatus()).append(")\n");
        }

        Map<Long, TransactionRecord> recent = new LinkedHashMap<>();
        for (Account account : accounts) {
            transactionRepository
                    .findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(account.getId(), account.getId())
                    .stream().limit(10)
                    .forEach(t -> recent.putIfAbsent(t.getId(), t));
        }
        sb.append("\nRecent transactions (newest first, up to 10):\n");
        recent.values().stream()
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .limit(10)
                .forEach(t -> sb.append("- ").append(t.getCreatedAt().toLocalDate())
                        .append(' ').append(t.getType())
                        .append(' ').append(t.getAmount().toPlainString()).append(' ').append(t.getCurrency())
                        .append(t.getDescription() != null ? " — " + t.getDescription() : "")
                        .append('\n'));

        List<Loan> loans = loanRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        if (!loans.isEmpty()) {
            sb.append("\nLoans:\n");
            for (Loan loan : loans) {
                sb.append("- Loan #").append(loan.getId())
                        .append(": principal ").append(loan.getPrincipal().toPlainString())
                        .append(", outstanding ").append(loan.getOutstanding().toPlainString())
                        .append(", EMI ").append(loan.getMonthlyEmi().toPlainString())
                        .append("/month, ").append(loan.getPaidMonths()).append('/')
                        .append(loan.getTermMonths()).append(" paid, status ")
                        .append(loan.getStatus()).append('\n');
            }
        }
        return sb.toString();
    }
}
