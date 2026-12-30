package com.affiliateos.backend.ai.application;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Canonical JSON + SHA-256 helpers used for input_hash and dedupe keys.
 * Deterministic for JSON-like values (Map/List/String/Number/Boolean/null):
 * object keys sorted, no insignificant whitespace, UTF-8. This is an internal
 * hash for idempotency comparisons, not the approval payload digest (JCS
 * binding lives in the approval policy and is implemented by the Decision
 * gateway in 4.8.6).
 */
public final class JsonHashing {

    private JsonHashing() {
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    public static String canonicalJson(Object value) {
        StringBuilder builder = new StringBuilder();
        write(builder, value);
        return builder.toString();
    }

    private static void write(StringBuilder builder, Object value) {
        if (value == null) {
            builder.append("null");
        } else if (value instanceof Map<?, ?> map) {
            TreeMap<String, Object> sorted = new TreeMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                sorted.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            builder.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> entry : sorted.entrySet()) {
                if (!first) {
                    builder.append(',');
                }
                first = false;
                writeString(builder, entry.getKey());
                builder.append(':');
                write(builder, entry.getValue());
            }
            builder.append('}');
        } else if (value instanceof Iterable<?> iterable) {
            List<Object> items = new ArrayList<>();
            iterable.forEach(items::add);
            builder.append('[');
            for (int index = 0; index < items.size(); index++) {
                if (index > 0) {
                    builder.append(',');
                }
                write(builder, items.get(index));
            }
            builder.append(']');
        } else if (value instanceof String text) {
            writeString(builder, text);
        } else if (value instanceof BigDecimal decimal) {
            builder.append(decimal.stripTrailingZeros().toPlainString());
        } else if (value instanceof Number || value instanceof Boolean) {
            builder.append(value);
        } else {
            writeString(builder, String.valueOf(value));
        }
    }

    private static void writeString(StringBuilder builder, String value) {
        builder.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> builder.append("\\\"");
                case '\\' -> builder.append("\\\\");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                default -> {
                    if (character < 0x20) {
                        builder.append(String.format("\\u%04x", (int) character));
                    } else {
                        builder.append(character);
                    }
                }
            }
        }
        builder.append('"');
    }
}
