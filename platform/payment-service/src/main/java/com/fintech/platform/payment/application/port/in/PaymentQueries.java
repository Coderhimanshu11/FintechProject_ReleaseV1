package com.fintech.platform.payment.application.port.in;

import java.util.List;
import java.util.UUID;

public interface PaymentQueries {

    PaymentView byId(UUID paymentId);

    PaymentPage byAccount(UUID accountId, int page, int size);

    record PaymentPage(List<PaymentView> payments, int page, int size, long totalElements) {
    }
}
