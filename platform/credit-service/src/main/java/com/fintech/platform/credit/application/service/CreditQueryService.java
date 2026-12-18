package com.fintech.platform.credit.application.service;

import com.fintech.platform.credit.application.port.in.ApplicationView;
import com.fintech.platform.credit.application.port.in.CreditQueries;
import com.fintech.platform.credit.application.port.in.InstallmentView;
import com.fintech.platform.credit.application.port.in.LoanView;
import com.fintech.platform.credit.application.port.out.CreditStorePort;
import com.fintech.platform.credit.domain.exception.ApplicationNotFoundException;
import com.fintech.platform.credit.domain.exception.LoanNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class CreditQueryService implements CreditQueries {

    private final CreditStorePort store;

    public CreditQueryService(CreditStorePort store) {
        this.store = store;
    }

    @Override
    public ApplicationView application(UUID applicationId) {
        return store.findApplicationById(applicationId)
                .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
    }

    @Override
    public LoanView loan(UUID loanId) {
        return store.findLoanById(loanId).orElseThrow(() -> new LoanNotFoundException(loanId));
    }

    @Override
    public List<LoanView> loansForCustomer(UUID customerId) {
        return store.findLoansByCustomer(customerId);
    }

    @Override
    public List<InstallmentView> schedule(UUID loanId) {
        List<InstallmentView> schedule = store.findSchedule(loanId);
        if (schedule.isEmpty()) {
            // An existing loan always has a schedule — they are written in one
            // transaction. Empty means the loan does not exist.
            throw new LoanNotFoundException(loanId);
        }
        return schedule;
    }
}
