package com.fintech.platform.notification.adapter.out.delivery;

import com.fintech.platform.notification.application.port.out.DeliveryProviderPort;
import com.fintech.platform.notification.domain.model.NotificationChannel;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/**
 * Email via an HTTP provider API.
 *
 * <p>Translates transport reality into the two outcomes the retry policy needs. A 4xx is
 * a <em>rejection</em> — an invalid address will be exactly as invalid in six hours, so
 * retrying it burns quota and delays the support signal. Everything else is an
 * <em>outage</em>: unknown, and worth retrying on the long backoff.
 */
@Component
class EmailDeliveryAdapter implements DeliveryProviderPort {

    private static final Logger log = LoggerFactory.getLogger(EmailDeliveryAdapter.class);

    private final EmailProviderClient client;

    EmailDeliveryAdapter(EmailProviderClient client) {
        this.client = client;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public DeliveryResult send(DeliveryRequest request) {
        try {
            String providerId = client.send(request.notificationId().toString(),
                    request.recipientId().toString(), request.subject(), request.body());
            return DeliveryResult.accepted(providerId);
        } catch (HttpClientErrorException e) {
            // An answer, not a blip. Never retried.
            log.warn("Email provider rejected notification {}: {}",
                    request.notificationId(), e.getStatusCode());
            return DeliveryResult.rejected("PROVIDER_REJECTED_" + e.getStatusCode().value());
        } catch (CallNotPermittedException e) {
            return DeliveryResult.unavailable("PROVIDER_CIRCUIT_OPEN");
        } catch (RestClientException e) {
            // Deliberately not logging the exception message at INFO: provider errors can
            // echo the recipient address back, and that is PII (design §14).
            return DeliveryResult.unavailable("PROVIDER_UNAVAILABLE");
        }
    }
}
