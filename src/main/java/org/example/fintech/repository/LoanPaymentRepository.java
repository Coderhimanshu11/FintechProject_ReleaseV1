package org.example.fintech.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.example.fintech.model.LoanPayment;

public interface LoanPaymentRepository extends JpaRepository<LoanPayment, Long> {

    List<LoanPayment> findByLoanIdOrderByInstallmentNoAsc(Long loanId);
}
