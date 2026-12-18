package org.example.fintech.dto.response;

import org.example.fintech.model.Beneficiary;
import java.time.LocalDateTime;

public record BeneficiaryResponse(
        Long id,
        String name,
        String accountNumber,
        String nickname,
        LocalDateTime createdAt
) {
    public static BeneficiaryResponse from(Beneficiary b) {
        return new BeneficiaryResponse(b.getId(), b.getName(), b.getAccountNumber(),
                b.getNickname(), b.getCreatedAt());
    }
}
