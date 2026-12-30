package com.affiliateos.backend.notification.application;

import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Strict whitelist template renderer (4.12 design §3.3.4 / §7): only the
 * variables declared by the template may be supplied, every declared variable
 * must be present with a scalar value, placeholders outside the whitelist are
 * rejected, and substituted values are HTML-escaped. No expressions, no
 * nested templates, no user-provided template bodies.
 */
@Component
public class TemplateRenderer {

    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]{0,63})\\}");

    public String render(
            String template,
            java.util.List<String> declaredVariables,
            Map<String, Object> variables
    ) {
        if (template == null) {
            throw new NotificationValidationException("Template text is missing.");
        }
        Map<String, Object> supplied = variables == null ? Map.of() : variables;
        Set<String> allowed = new LinkedHashSet<>(
                declaredVariables == null ? java.util.List.of() : declaredVariables
        );
        for (String key : supplied.keySet()) {
            if (!allowed.contains(key)) {
                throw new NotificationValidationException(
                        "Unknown template variable: " + key
                );
            }
        }
        for (String name : allowed) {
            if (!supplied.containsKey(name) || supplied.get(name) == null) {
                throw new NotificationValidationException(
                        "Missing template variable: " + name
                );
            }
        }

        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!allowed.contains(name)) {
                throw new NotificationValidationException(
                        "Template placeholder is not allowed: " + name
                );
            }
            String value = scalarValue(name, supplied.get(name));
            matcher.appendReplacement(out, Matcher.quoteReplacement(escapeHtml(value)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String scalarValue(String name, Object value) {
        if (value instanceof String stringValue) {
            return stringValue;
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        throw new NotificationValidationException(
                "Template variable must be a scalar value: " + name
        );
    }

    static String escapeHtml(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                default -> escaped.append(character);
            }
        }
        return escaped.toString();
    }
}
