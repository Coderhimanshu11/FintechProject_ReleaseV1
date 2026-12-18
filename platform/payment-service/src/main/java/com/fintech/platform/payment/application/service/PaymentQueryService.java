package com.fintech.platform.payment.application.service;

import com.fintech.platform.payment.application.port.in.PaymentQueries;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.application.port.out.PaymentStorePort;
import com.fintech.platform.payment.domain.exception.PaymentNotFoundException;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class PaymentQueryService implements PaymentQueries {

    private static final int MAX_PAGE_SIZE = 200;

    private final PaymentStorePort store;

    public PaymentQueryService(PaymentStorePort store) {
        this.store = store;
    }

    @Override
    public PaymentView byId(UUID paymentId) {
        return store.findById(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
    }

    @Override
    public PaymentPage byAccount(UUID accountId, int page, int size) {
        return store.pageByAccount(accountId, page, Math.min(size, MAX_PAGE_SIZE));
    }
}
