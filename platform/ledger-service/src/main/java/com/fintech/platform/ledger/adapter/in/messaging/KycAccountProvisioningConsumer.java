package com.fintech.platform.ledger.adapter.in.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintech.platform.ledger.application.port.in.ProvisionPrimaryAccountUseCase;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class KycAccountProvisioningConsumer {

    private static final Logger log =
            LoggerFactory.getLogger(KycAccountProvisioningConsumer.class);

    private static final String KYC_VERIFIED =
            "customer.kyc_verified";

    private static final int SUPPORTED_VERSION = 1;

    private final ObjectMapper objectMapper;
    private final ProvisionPrimaryAccountUseCase provisioningService;
    private final String currency;

    public KycAccountProvisioningConsumer(
            ObjectMapper objectMapper,
            ProvisionPrimaryAccountUseCase provisioningService,
            @Value("${ledger.provisioning.primary-deposit-currency}") String currency) {

        this.objectMapper = objectMapper;
        this.provisioningService = provisioningService;
        this.currency = currency;
    }

    @KafkaListener(
            topics = "${ledger.provisioning.topic}",
            groupId = "${ledger.provisioning.consumer-group}"
    )
    public void onKycEvent(String message) throws JsonProcessingException {

        JsonNode envelope = objectMapper.readTree(message);

        String eventType = envelope.path("type").asText(null);

        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException(
                    "KYC event is missing its event type");
        }

        // Ignore events that do not trigger account provisioning.
        if (!KYC_VERIFIED.equals(eventType)) {
            log.debug("Ignoring KYC topic event type={}", eventType);
            return;
        }

        int version = envelope.path("version").asInt(-1);

        if (version != SUPPORTED_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported KYC event version: " + version);
        }

        JsonNode payload = envelope.path("payload");

        String customerIdValue =
                payload.path("customerId").asText(null);

        if (customerIdValue == null || customerIdValue.isBlank()) {
            throw new IllegalArgumentException(
                    "KYC verified event is missing customerId");
        }

        UUID customerId;

        try {
            customerId = UUID.fromString(customerIdValue);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "Invalid customerId in KYC event: " + customerIdValue,
                    exception);
        }

        // Provisioning service handles duplicate delivery safely.
        var account = provisioningService.provision(
                new ProvisionPrimaryAccountUseCase.ProvisionPrimaryAccountCommand(
                        customerId,
                        currency
                )
        );

        log.info(
                "Primary deposit account provisioned. customerId={}, accountId={}",
                customerId,
                account.id()
        );
    }
}