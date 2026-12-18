package org.example.fintech.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.example.fintech.model.Loan;
import org.example.fintech.model.enums.LoanStatus;

public record LoanResponse(
        Long id,
        String accountNumber,
        BigDecimal principal,
        BigDecimal annualRatePct,
        int termMonths,
        BigDecimal monthlyEmi,
        BigDecimal outstanding,
        int paidMonths,
        LoanStatus status,
        String purpose,
        LocalDateTime createdAt
) {
    public static LoanResponse from(Loan loan) {
        return new LoanResponse(
                loan.getId(),
                loan.getAccount().getAccountNumber(),
                loan.getPrincipal(),
                loan.getAnnualRatePct(),
                loan.getTermMonths(),
                loan.getMonthlyEmi(),
                loan.getOutstanding(),
                loan.getPaidMonths(),
                loan.getStatus(),
                loan.getPurpose(),
                loan.getCreatedAt());
    }
}
