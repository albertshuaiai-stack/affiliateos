package com.affiliateos.backend.ai.application;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 4.8.4 handler for content.create_draft_version (PREPARE / MEDIUM WRITE,
 * no approval, DRAFT only). The 4.5 content module does not exist yet, so this
 * is a stub adapter; the real handler will delegate to the 4.5 application
 * service when the module lands.
 */
@Component
public class ContentCreateDraftVersionHandler implements ToolHandler {

    @Override
    public String handlerKey() {
        return "content.create_draft_version";
    }

    @Override
    public Map<String, Object> execute(ToolCallContext context, Map<String, Object> arguments) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tool", "content.create_draft_version");
        result.put("status", "STUB");
        result.put("draftCreated", false);
        result.put("note", "4.8.4 stub handler; 4.5 content module not built yet");
        return result;
    }
}
