package com.fintech.platform.commons.event;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EventEnvelopeTest {

    record SamplePayload(String value) {
    }

    @Test
    void factoryAssignsIdentityAndTimestamp() {
        EventEnvelope<SamplePayload> envelope = EventEnvelope.of(
                "acct-123", "ledger.posting.recorded", 1, null, new SamplePayload("x"));
        assertThat(envelope.eventId()).isNotNull();
        assertThat(envelope.occurredAt()).isNotNull();
        assertThat(envelope.aggregateId()).isEqualTo("acct-123");
        assertThat(envelope.version()).isEqualTo(1);
    }

    @Test
    void rejectsInvalidVersion() {
        assertThatThrownBy(() ->
                EventEnvelope.of("a", "t", 0, null, new SamplePayload("x")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMissingPayload() {
        assertThatThrownBy(() ->
                EventEnvelope.of("a", "t", 1, null, null))
                .isInstanceOf(NullPointerException.class);
    }
}
