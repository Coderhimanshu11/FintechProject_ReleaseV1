package com.fintech.platform.notification.domain.service;

import com.fintech.platform.notification.domain.exception.TemplateRenderException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplateRendererTest {

    @Test
    void substitutesNamedPlaceholders() {
        String rendered = TemplateRenderer.render(
                "Hi {{name}}, your payment of {{amount}} completed.",
                Map.of("name", "Alice", "amount", "250.00"));

        assertThat(rendered).isEqualTo("Hi Alice, your payment of 250.00 completed.");
    }

    @Test
    void toleratesWhitespaceInsideBraces() {
        assertThat(TemplateRenderer.render("Hi {{ name }}", Map.of("name", "Alice")))
                .isEqualTo("Hi Alice");
    }

    @Test
    void substitutesRepeatedPlaceholders() {
        assertThat(TemplateRenderer.render("{{a}}-{{a}}", Map.of("a", "x"))).isEqualTo("x-x");
    }

    @Test
    void failsLoudlyOnAMissingValue() {
        // "Your payment of  has completed" reaching a customer is worse than a failed
        // notification that alerts an operator.
        assertThatThrownBy(() -> TemplateRenderer.render("Paid {{amount}}", Map.of()))
                .isInstanceOf(TemplateRenderException.class)
                .hasMessageContaining("amount");
    }

    @Test
    void ignoresExtraValues() {
        // Events grow fields over time; a template that does not use a new one is fine.
        assertThat(TemplateRenderer.render("Hi {{name}}",
                Map.of("name", "Alice", "unused", "x"))).isEqualTo("Hi Alice");
    }

    @Test
    void treatsDollarAndBackslashInValuesAsLiteralText() {
        // Without Matcher.quoteReplacement these are regex group references: "$1" would
        // throw or silently corrupt the message. Currency values contain '$' constantly.
        assertThat(TemplateRenderer.render("Amount: {{amount}}", Map.of("amount", "$1,500\\00")))
                .isEqualTo("Amount: $1,500\\00");
    }

    @Test
    void doesNotEvaluateExpressions() {
        // The renderer is intentionally not an expression engine: templates live in a
        // database row, and an engine there is remote code execution.
        String rendered = TemplateRenderer.render("Value: {{v}}",
                Map.of("v", "${T(java.lang.Runtime).getRuntime()}"));

        assertThat(rendered).isEqualTo("Value: ${T(java.lang.Runtime).getRuntime()}");
    }

    @Test
    void leavesUnmatchedBracesAlone() {
        assertThat(TemplateRenderer.render("100% {sure} {{v}}", Map.of("v", "ok")))
                .isEqualTo("100% {sure} ok");
    }

    @Test
    void rejectsANullTemplate() {
        assertThatThrownBy(() -> TemplateRenderer.render(null, Map.of()))
                .isInstanceOf(TemplateRenderException.class);
    }

    @Test
    void reportsRenderabilityWithoutThrowing() {
        assertThat(TemplateRenderer.isRenderable("Hi {{name}}", Map.of("name", "A"))).isTrue();
        assertThat(TemplateRenderer.isRenderable("Hi {{name}}", Map.of())).isFalse();
        assertThat(TemplateRenderer.isRenderable("No placeholders", Map.of())).isTrue();
    }
}
