package com.fintech.platform.customer.domain.service;

import com.fintech.platform.customer.domain.exception.IncompleteKycEvidenceException;
import com.fintech.platform.customer.domain.model.DocumentType;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;

class KycReadinessPolicyTest {

    private final KycReadinessPolicy policy = new KycReadinessPolicy();

    @Test
    void acceptsTheRequiredSet() {
        assertThatCode(() -> policy.ensureReadyForReview(
                EnumSet.of(DocumentType.ID_PROOF, DocumentType.ADDRESS_PROOF)))
                .doesNotThrowAnyException();
    }

    @Test
    void extraDocumentsAreHarmless() {
        assertThatCode(() -> policy.ensureReadyForReview(EnumSet.allOf(DocumentType.class)))
                .doesNotThrowAnyException();
    }

    @Test
    void reportsExactlyWhatIsMissing() {
        assertThatThrownBy(() -> policy.ensureReadyForReview(Set.of(DocumentType.ID_PROOF)))
                .isInstanceOf(IncompleteKycEvidenceException.class)
                .satisfies(e -> assertThat(((IncompleteKycEvidenceException) e).missing())
                        .containsExactly(DocumentType.ADDRESS_PROOF));
    }

    @Test
    void emptyEvidenceReportsBothRequiredTypes() {
        assertThatThrownBy(() -> policy.ensureReadyForReview(Set.of()))
                .isInstanceOf(IncompleteKycEvidenceException.class)
                .satisfies(e -> assertThat(((IncompleteKycEvidenceException) e).missing())
                        .containsExactlyInAnyOrder(DocumentType.ID_PROOF,
                                DocumentType.ADDRESS_PROOF));
    }
}
