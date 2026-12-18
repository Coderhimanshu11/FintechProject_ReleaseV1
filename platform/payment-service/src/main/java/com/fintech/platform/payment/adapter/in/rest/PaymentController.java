package com.fintech.platform.payment.adapter.in.rest;

import com.fintech.platform.payment.adapter.in.rest.PaymentDtos.InitiatePaymentRequest;
import com.fintech.platform.payment.adapter.in.rest.PaymentDtos.PaymentPageResponse;
import com.fintech.platform.payment.adapter.in.rest.PaymentDtos.PaymentResponse;
import com.fintech.platform.payment.application.port.in.InitiatePaymentUseCase;
import com.fintech.platform.payment.application.port.in.InitiatePaymentUseCase.PaymentResult;
import com.fintech.platform.payment.application.port.in.PaymentQueries;
import com.fintech.platform.payment.application.port.in.PaymentView;
import com.fintech.platform.payment.domain.model.PaymentStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v1/payments")
@Validated
class PaymentController {

    private final InitiatePaymentUseCase initiatePayment;
    private final PaymentQueries queries;

    PaymentController(InitiatePaymentUseCase initiatePayment, PaymentQueries queries) {
        this.initiatePayment = initiatePayment;
        this.queries = queries;
    }

    /**
     * Status mapping (design §5): 201 completed synchronously · 202 accepted but
     * parked (ledger outage — recovery finishes it) · 200 idempotent replay ·
     * 422 problem (with paymentId) when the saga ends FAILED.
     */
    @PostMapping
    ResponseEntity<?> initiate(
            @RequestHeader("Idempotency-Key")
            @NotBlank @Size(max = 100) String idempotencyKey,

            @RequestHeader(value = "X-Requested-By", defaultValue = "anonymous")
            @Size(max = 64) String requestedByHeader,

            @AuthenticationPrincipal Jwt jwt,

            @Valid @RequestBody InitiatePaymentRequest request) {

        // A verified JWT subject takes priority over a caller-provided header.
        String requestedBy = jwt != null
                ? jwt.getSubject()
                : requestedByHeader;

        PaymentResult result = initiatePayment.initiate(
                request.toCommand(idempotencyKey, requestedBy));

        PaymentView payment = result.payment();

        if (payment.status() == PaymentStatus.FAILED && !result.replay()) {
            return ResponseEntity.unprocessableEntity().body(failedProblem(payment));
        }

        HttpStatus status = result.replay() ? HttpStatus.OK
                : payment.status() == PaymentStatus.COMPLETED
                ? HttpStatus.CREATED : HttpStatus.ACCEPTED;

        return ResponseEntity.status(status).body(PaymentResponse.from(payment));
    }

    @GetMapping("/{paymentId}")
    PaymentResponse byId(@PathVariable UUID paymentId) {
        return PaymentResponse.from(queries.byId(paymentId));
    }

    @GetMapping
    PaymentPageResponse byAccount(@RequestParam UUID accountId,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "50") int size) {
        return PaymentPageResponse.from(queries.byAccount(accountId, page, size));
    }

    private ProblemDetail failedProblem(PaymentView payment) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_ENTITY, "Payment failed: " + payment.failureReason());
        problem.setTitle("PAYMENT_FAILED");
        problem.setProperty("code", payment.failureReason());
        problem.setProperty("paymentId", payment.id());
        return problem;
    }
}
