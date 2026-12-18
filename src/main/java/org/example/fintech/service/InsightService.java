package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.example.fintech.dto.response.SpendingInsightsResponse;
import org.example.fintech.dto.response.SpendingInsightsResponse.MonthlyFlow;
import org.example.fintech.dto.response.SpendingInsightsResponse.TypeTotal;
import org.example.fintech.dto.response.TransactionResponse;
import org.example.fintech.model.Account;
import org.example.fintech.model.TransactionRecord;
import org.example.fintech.model.User;
import org.example.fintech.repository.AccountRepository;
import org.example.fintech.repository.TransactionRepository;

/**
 * Rule-based spending analysis over the user's last 90 days of transactions.
 * "Inflow" = money arriving from outside the user's own accounts;
 * "outflow" = money leaving to outside; transfers between a user's own
 * accounts are excluded from both.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InsightService {

    private final UserService userService;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;

    @Transactional(readOnly = true)
    public SpendingInsightsResponse spending(String username) {
        User user = userService.requireByUsername(username);
        List<Account> accounts = accountRepository.findAllByOwnerIdOrderByIdAsc(user.getId());
        Set<Long> myAccountIds = accounts.stream().map(Account::getId).collect(Collectors.toSet());

        LocalDateTime since = LocalDateTime.now().minusDays(90);
        Map<Long, TransactionRecord> txns = new LinkedHashMap<>();
        for (Account account : accounts) {
            transactionRepository
                    .findBySourceAccountIdOrDestinationAccountIdOrderByCreatedAtDesc(account.getId(), account.getId())
                    .stream()
                    .filter(t -> t.getCreatedAt().isAfter(since))
                    .forEach(t -> txns.putIfAbsent(t.getId(), t));
        }

        BigDecimal totalIn = BigDecimal.ZERO;
        BigDecimal totalOut = BigDecimal.ZERO;
        Map<YearMonth, BigDecimal[]> byMonth = new TreeMap<>();
        Map<String, BigDecimal> outByType = new TreeMap<>();
        List<TransactionRecord> outgoing = new ArrayList<>();

        for (TransactionRecord t : txns.values()) {
            boolean sourceMine = t.getSourceAccount() != null && myAccountIds.contains(t.getSourceAccount().getId());
            boolean destMine = t.getDestinationAccount() != null && myAccountIds.contains(t.getDestinationAccount().getId());
            if (sourceMine && destMine) {
                continue; // internal transfer between own accounts
            }
            YearMonth month = YearMonth.from(t.getCreatedAt());
            BigDecimal[] flows = byMonth.computeIfAbsent(month, m -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            if (destMine) {
                totalIn = totalIn.add(t.getAmount());
                flows[0] = flows[0].add(t.getAmount());
            } else if (sourceMine) {
                totalOut = totalOut.add(t.getAmount());
                flows[1] = flows[1].add(t.getAmount());
                outByType.merge(t.getType().name(), t.getAmount(), BigDecimal::add);
                outgoing.add(t);
            }
        }

        List<MonthlyFlow> monthly = byMonth.entrySet().stream()
                .map(e -> new MonthlyFlow(e.getKey().toString(), e.getValue()[0], e.getValue()[1]))
                .toList();
        List<TypeTotal> byType = outByType.entrySet().stream()
                .map(e -> new TypeTotal(e.getKey(), e.getValue()))
                .sorted(Comparator.comparing(TypeTotal::total).reversed())
                .toList();
        List<TransactionResponse> topOutgoing = outgoing.stream()
                .sorted(Comparator.comparing(TransactionRecord::getAmount).reversed())
                .limit(5)
                .map(TransactionResponse::from)
                .toList();

        log.debug("insights computed user={} accounts={} transactions={} inflow={} outflow={}",
                username, accounts.size(), txns.size(), totalIn, totalOut);
        return new SpendingInsightsResponse(totalIn, totalOut, totalIn.subtract(totalOut), "USD",
                monthly, byType, topOutgoing, buildTips(totalIn, totalOut, outgoing, accounts));
    }

    private List<String> buildTips(BigDecimal in, BigDecimal out,
                                   List<TransactionRecord> outgoing, List<Account> accounts) {
        List<String> tips = new ArrayList<>();
        if (out.compareTo(in) > 0) {
            tips.add("Your outflow exceeded your inflow over the last 90 days — consider setting a monthly budget.");
        } else if (in.signum() > 0) {
            BigDecimal savedPct = in.subtract(out)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(in, 0, java.math.RoundingMode.HALF_UP);
            tips.add("You kept " + savedPct + "% of your inflow over the last 90 days. Nice work.");
        }
        if (!outgoing.isEmpty() && out.signum() > 0) {
            TransactionRecord largest = outgoing.stream()
                    .max(Comparator.comparing(TransactionRecord::getAmount))
                    .orElseThrow();
            if (largest.getAmount().multiply(BigDecimal.valueOf(100))
                    .divide(out, 0, java.math.RoundingMode.HALF_UP)
                    .compareTo(BigDecimal.valueOf(30)) >= 0) {
                tips.add("A single transaction of " + largest.getAmount() + " " + largest.getCurrency()
                        + " made up a large share of your spending — double-check large payments.");
            }
        }
        if (accounts.size() == 1) {
            tips.add("Consider opening a second account to separate savings from day-to-day spending.");
        }
        if (tips.isEmpty()) {
            tips.add("Not enough activity in the last 90 days to generate insights — make a few transactions first.");
        }
        return tips;
    }
}
