package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.request.BeneficiaryRequest;
import org.example.fintech.dto.response.BeneficiaryResponse;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.Account;
import org.example.fintech.model.Beneficiary;
import org.example.fintech.model.User;
import org.example.fintech.model.enums.AuditAction;
import org.example.fintech.repository.AccountRepository;
import org.example.fintech.repository.BeneficiaryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/** Saved payees for quick transfers. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BeneficiaryService {

    private final BeneficiaryRepository beneficiaryRepository;
    private final AccountRepository accountRepository;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public List<BeneficiaryResponse> list(String username) {
        User user = userService.requireByUsername(username);
        return beneficiaryRepository.findByUserIdOrderByNameAsc(user.getId()).stream()
                .map(BeneficiaryResponse::from)
                .toList();
    }

    @Transactional
    public BeneficiaryResponse add(String username, BeneficiaryRequest request) {
        User user = userService.requireByUsername(username);
        Account target = accountRepository.findByAccountNumber(request.accountNumber())
                .orElseThrow(() -> ApiException.notFound("No account exists with number " + request.accountNumber()));
        if (target.isSystemAccount()) {
            throw ApiException.unprocessable("System accounts cannot be saved as beneficiaries");
        }
        if (target.isOwnedBy(user)) {
            throw ApiException.unprocessable("Your own account cannot be saved as a beneficiary");
        }
        if (beneficiaryRepository.existsByUserIdAndAccountNumber(user.getId(), request.accountNumber())) {
            throw ApiException.conflict("Beneficiary already saved");
        }

        Beneficiary beneficiary = beneficiaryRepository.save(Beneficiary.builder()
                .userId(user.getId())
                .name(request.name())
                .accountNumber(request.accountNumber())
                .nickname(request.nickname())
                .build());
        auditService.record(username, AuditAction.BENEFICIARY_ADDED, "beneficiary=" + beneficiary.getId());
        log.info("beneficiary added user={} beneficiary={}", username, beneficiary.getId());
        return BeneficiaryResponse.from(beneficiary);
    }

    @Transactional
    public void remove(String username, Long beneficiaryId) {
        User user = userService.requireByUsername(username);
        Beneficiary beneficiary = beneficiaryRepository.findByIdAndUserId(beneficiaryId, user.getId())
                .orElseThrow(() -> ApiException.notFound("Beneficiary not found"));
        beneficiaryRepository.delete(beneficiary);
        auditService.record(username, AuditAction.BENEFICIARY_REMOVED, "beneficiary=" + beneficiaryId);
        log.info("beneficiary removed user={} beneficiary={}", username, beneficiaryId);
    }
}
