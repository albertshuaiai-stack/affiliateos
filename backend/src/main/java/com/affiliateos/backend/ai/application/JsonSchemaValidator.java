package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentToolValidationException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Minimal JSON-Schema subset validator for tool arguments (4.8 §6.1). The
 * seeded tool schemas are placeholders today; this validator enforces the
 * keywords the registry is expected to use and fails closed on type mismatches:
 * type (string or list), properties, required, additionalProperties (boolean
 * schema), items, minItems/maxItems, enum, minimum/maximum, minLength/maxLength,
 * pattern. Unknown keywords are ignored.
 */
public final class JsonSchemaValidator {

    private JsonSchemaValidator() {
    }

    public static void validate(Map<String, Object> schema, Object value) {
        validateNode(schema, value, "arguments");
    }

    private static void validateNode(Map<String, Object> schema, Object value, String path) {
        if (schema == null || schema.isEmpty()) {
            return;
        }
        Object type = schema.get("type");
        if (type != null) {
            List<?> types = type instanceof List<?> list ? list : List.of(type);
            boolean matches = types.stream().anyMatch(candidate -> matchesType(String.valueOf(candidate), value));
            if (!matches) {
                throw invalid(path, "type");
            }
        }
        if (schema.get("enum") instanceof List<?> allowed && !allowed.contains(value)) {
            throw invalid(path, "enum");
        }
        if (value instanceof Map<?, ?> map) {
            validateObject(schema, map, path);
        } else if (value instanceof List<?> list) {
            validateArray(schema, list, path);
        } else if (value instanceof String text) {
            validateString(schema, text, path);
        } else if (value instanceof Number number) {
            validateNumber(schema, number, path);
        }
    }

    private static void validateObject(Map<String, Object> schema, Map<?, ?> map, String path) {
        if (schema.get("required") instanceof List<?> required) {
            for (Object field : required) {
                if (field != null && !map.containsKey(String.valueOf(field))) {
                    throw invalid(path, "required");
                }
            }
        }
        Object propertiesRaw = schema.get("properties");
        Map<?, ?> properties = propertiesRaw instanceof Map<?, ?> candidate ? candidate : Map.of();
        Object additional = schema.get("additionalProperties");
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = String.valueOf(entry.getKey());
            Object propertySchema = properties.get(key);
            if (propertySchema instanceof Map<?, ?> propertyMap) {
                validateNode(stringKeyMap(propertyMap), entry.getValue(), path + "." + key);
            } else if (Boolean.FALSE.equals(additional)) {
                throw invalid(path, "additionalProperties");
            } else if (additional instanceof Map<?, ?> additionalMap) {
                validateNode(stringKeyMap(additionalMap), entry.getValue(), path + "." + key);
            }
        }
    }

    private static void validateArray(Map<String, Object> schema, List<?> list, String path) {
        if (schema.get("minItems") instanceof Number min && list.size() < min.intValue()) {
            throw invalid(path, "minItems");
        }
        if (schema.get("maxItems") instanceof Number max && list.size() > max.intValue()) {
            throw invalid(path, "maxItems");
        }
        if (schema.get("items") instanceof Map<?, ?> itemSchema) {
            for (int index = 0; index < list.size(); index++) {
                validateNode(stringKeyMap(itemSchema), list.get(index), path + "[" + index + "]");
            }
        }
    }

    private static void validateString(Map<String, Object> schema, String text, String path) {
        if (schema.get("minLength") instanceof Number min && text.length() < min.intValue()) {
            throw invalid(path, "minLength");
        }
        if (schema.get("maxLength") instanceof Number max && text.length() > max.intValue()) {
            throw invalid(path, "maxLength");
        }
        if (schema.get("pattern") instanceof String pattern && !Pattern.compile(pattern).matcher(text).find()) {
            throw invalid(path, "pattern");
        }
    }

    private static void validateNumber(Map<String, Object> schema, Number number, String path) {
        BigDecimal value = new BigDecimal(number.toString());
        if (schema.get("minimum") instanceof Number min && value.compareTo(new BigDecimal(min.toString())) < 0) {
            throw invalid(path, "minimum");
        }
        if (schema.get("maximum") instanceof Number max && value.compareTo(new BigDecimal(max.toString())) > 0) {
            throw invalid(path, "maximum");
        }
    }

    private static boolean matchesType(String type, Object value) {
        return switch (type) {
            case "object" -> value instanceof Map<?, ?>;
            case "array" -> value instanceof List<?>;
            case "string" -> value instanceof String;
            case "number" -> value instanceof Number;
            case "integer" -> value instanceof Integer || value instanceof Long || value instanceof Short
                    || (value instanceof BigDecimal decimal
                    && decimal.stripTrailingZeros().scale() <= 0);
            case "boolean" -> value instanceof Boolean;
            case "null" -> value == null;
            default -> true;
        };
    }

    private static Map<String, Object> stringKeyMap(Map<?, ?> map) {
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        map.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private static AgentToolValidationException invalid(String path, String keyword) {
        return new AgentToolValidationException("Tool arguments are invalid (" + path + ": " + keyword + ").");
    }
}
