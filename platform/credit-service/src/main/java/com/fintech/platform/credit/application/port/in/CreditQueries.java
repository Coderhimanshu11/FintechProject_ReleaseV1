package com.fintech.platform.credit.application.port.in;

import java.util.List;
import java.util.UUID;

/** Read side. Separated from the command use cases so reads never acquire write paths. */
public interface CreditQueries {

    ApplicationView application(UUID applicationId);

    LoanView loan(UUID loanId);

    List<LoanView> loansForCustomer(UUID customerId);

    List<InstallmentView> schedule(UUID loanId);
}
