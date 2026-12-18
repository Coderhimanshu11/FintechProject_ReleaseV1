package com.fintech.platform.notification.domain.service;

import com.fintech.platform.notification.domain.exception.TemplateRenderException;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal {@code {{placeholder}}} substitution.
 *
 * <p>Deliberately not a general template engine. Templates here are rendered from
 * untrusted-ish domain data into messages sent to humans; a full engine (SpEL, Velocity,
 * Freemarker with unrestricted access) turns a template row in a database into remote
 * code execution. Substitution of named placeholders is the entire required feature set,
 * and it cannot execute anything.
 *
 * <p>A missing placeholder throws rather than rendering an empty string: a customer
 * receiving "Your payment of  has completed" is worse than a failed notification that
 * alerts an operator.
 */
public final class TemplateRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.]+)\\s*}}");

    private TemplateRenderer() {
    }

    public static String render(String template, Map<String, String> values) {
        if (template == null) {
            throw new TemplateRenderException("template body is null");
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = values.get(key);
            if (value == null) {
                throw new TemplateRenderException(
                        "template placeholder '" + key + "' has no value");
            }
            // quoteReplacement: a value containing $ or \ would otherwise be interpreted
            // as a regex group reference and either corrupt the message or throw.
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** Values that appear in no placeholder are ignored — events grow fields over time. */
    public static boolean isRenderable(String template, Map<String, String> values) {
        Matcher matcher = PLACEHOLDER.matcher(template == null ? "" : template);
        while (matcher.find()) {
            if (!values.containsKey(matcher.group(1))) {
                return false;
            }
        }
        return true;
    }
}
