package org.example.fintech.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record LoanApplyRequest(
        @NotBlank String accountNumber,

        @NotNull
        @DecimalMin(value = "100.00", message = "Minimum loan amount is 100")
        @DecimalMax(value = "1000000.00", message = "Maximum loan amount is 1,000,000")
        @Digits(integer = 15, fraction = 2)
        BigDecimal principal,

        @Min(value = 3, message = "Minimum term is 3 months")
        @Max(value = 360, message = "Maximum term is 360 months")
        int termMonths,

        @Size(max = 255) String purpose
) {
}
