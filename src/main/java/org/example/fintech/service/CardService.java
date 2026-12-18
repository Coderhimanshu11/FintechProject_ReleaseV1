package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.request.CardIssueRequest;
import org.example.fintech.dto.response.CardIssueResponse;
import org.example.fintech.dto.response.CardResponse;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.Account;
import org.example.fintech.model.Card;
import org.example.fintech.model.User;
import org.example.fintech.model.enums.AccountStatus;
import org.example.fintech.model.enums.AuditAction;
import org.example.fintech.model.enums.CardStatus;
import org.example.fintech.repository.AccountRepository;
import org.example.fintech.repository.CardRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class CardService {

    private static final String DEMO_BIN = "4"; // Visa-style demo range
    private static final int CARD_VALIDITY_YEARS = 4;

    private final CardRepository cardRepository;
    private final AccountRepository accountRepository;
    private final UserService userService;
    private final AuditService auditService;
    private final SecureRandom random = new SecureRandom();

    /**
     * Issues a card. The full number and CVV are generated once and returned to
     * the caller only; the database stores the masked number. Nothing sensitive
     * is logged.
     */
    @Transactional
    public CardIssueResponse issue(String username, CardIssueRequest request) {
        User user = userService.requireByUsername(username);
        Account account = resolveLinkedAccount(user, request.accountNumber());
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw ApiException.unprocessable("Cards can only be linked to an active account");
        }

        String fullNumber = generateCardNumber();
        String cvv = String.format("%03d", random.nextInt(1000));
        LocalDate expiry = LocalDate.now().plusYears(CARD_VALIDITY_YEARS);

        Card card = cardRepository.save(Card.builder()
                .user(user)
                .account(account)
                .maskedNumber("**** **** **** " + fullNumber.substring(12))
                .cardHolder(user.getFullName())
                .expiryMonth(expiry.getMonthValue())
                .expiryYear(expiry.getYear())
                .cardType(request.cardTypeOrDefault())
                .status(CardStatus.ACTIVE)
                .build());

        auditService.record(username, AuditAction.CARD_ISSUED,
                "card=" + card.getId() + " account=" + account.getAccountNumber());
        log.info("card issued user={} card={} account={} type={}",
                username, card.getId(), account.getAccountNumber(), card.getCardType());
        return new CardIssueResponse(CardResponse.from(card), formatNumber(fullNumber), cvv);
    }

    @Transactional(readOnly = true)
    public List<CardResponse> myCards(String username) {
        User user = userService.requireByUsername(username);
        return cardRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(CardResponse::from)
                .toList();
    }

    @Transactional
    public CardResponse changeStatus(String username, Long cardId, CardStatus newStatus) {
        User user = userService.requireByUsername(username);
        Card card = cardRepository.findById(cardId)
                .orElseThrow(() -> ApiException.notFound("Card not found"));
        if (!card.getUser().getId().equals(user.getId())) {
            log.warn("cross-user card access denied user={} card={}", username, cardId);
            throw ApiException.forbidden("Not your card");
        }
        CardStatus previous = card.getStatus();
        if (previous == CardStatus.CANCELLED) {
            throw ApiException.unprocessable("Cancelled cards cannot change status");
        }
        if (previous == newStatus) {
            log.debug("card status unchanged user={} card={} status={}", username, cardId, newStatus);
            return CardResponse.from(card);
        }
        card.setStatus(newStatus);
        auditService.record(username, auditActionFor(newStatus), "card=" + card.getId());
        log.info("card status changed user={} card={} {} -> {}", username, cardId, previous, newStatus);
        return CardResponse.from(card);
    }

    private Account resolveLinkedAccount(User user, String accountNumber) {
        if (accountNumber == null || accountNumber.isBlank()) {
            return accountRepository.findAllByOwnerIdOrderByIdAsc(user.getId()).stream()
                    .findFirst()
                    .orElseThrow(() -> ApiException.unprocessable("No account to link the card to"));
        }
        Account account = accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> ApiException.notFound("Account not found"));
        if (!account.isOwnedBy(user)) {
            log.warn("cross-user account access denied user={} account={}", user.getUsername(), accountNumber);
            throw ApiException.forbidden("Not your account");
        }
        return account;
    }

    private static AuditAction auditActionFor(CardStatus status) {
        return switch (status) {
            case ACTIVE -> AuditAction.CARD_UNFROZEN;
            case FROZEN -> AuditAction.CARD_FROZEN;
            case CANCELLED -> AuditAction.CARD_CANCELLED;
        };
    }

    /** 16 digits, Luhn-valid, starting with the demo BIN. */
    private String generateCardNumber() {
        StringBuilder sb = new StringBuilder(DEMO_BIN);
        while (sb.length() < 15) {
            sb.append(random.nextInt(10));
        }
        sb.append(luhnCheckDigit(sb));
        return sb.toString();
    }

    private static int luhnCheckDigit(CharSequence partial) {
        int sum = 0;
        boolean doubleIt = true;
        for (int i = partial.length() - 1; i >= 0; i--) {
            int d = partial.charAt(i) - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return (10 - (sum % 10)) % 10;
    }

    private static String formatNumber(String number) {
        return number.replaceAll("(.{4})(?=.)", "$1 ");
    }
}
