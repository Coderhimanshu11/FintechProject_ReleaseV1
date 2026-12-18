package com.fintech.platform.credit.application.port.out;

import java.util.UUID;

/**
 * Credit's local view of whether a customer may borrow.
 *
 * <p>Fed by {@code CustomerKycApproved} events, not by a synchronous call. Asking
 * customer-service at disbursement time would make credit's availability the product of
 * customer-service's, and "was this customer verified" does not change on a
 * second-by-second basis — eventual consistency is the correct trade here (design §23).
 */
public interface CustomerProfilePort {

    boolean isKycVerified(UUID customerId);

    long monthlyIncomeMinor(UUID customerId);

    /** Sum of EMIs already committed across this customer's active loans. */
    long existingMonthlyObligationsMinor(UUID customerId);
}
