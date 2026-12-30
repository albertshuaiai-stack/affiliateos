package com.affiliateos.backend.ai.application;

import java.util.LinkedHashMap;
import java.util.Map;

/** Builds audit metadata maps. Values must be whitelisted scalars only (no prompts, payloads, secrets). */
final class AiAudit {

    private AiAudit() {
    }

    static Map<String, Object> metadata(Object... pairs) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            Object value = pairs[index + 1];
            if (value != null) {
                metadata.put(String.valueOf(pairs[index]), value);
            }
        }
        return metadata;
    }
}
