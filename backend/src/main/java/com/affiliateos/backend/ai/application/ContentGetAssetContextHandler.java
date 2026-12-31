package com.affiliateos.backend.ai.application;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 4.8.4 handler for content.get_asset_context (READ). Stub adapter until the
 * 4.5 content module exposes the asset context application service.
 */
@Component
public class ContentGetAssetContextHandler implements ToolHandler {

    @Override
    public String handlerKey() {
        return "content.get_asset_context";
    }

    @Override
    public Map<String, Object> execute(ToolCallContext context, Map<String, Object> arguments) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tool", "content.get_asset_context");
        result.put("status", "STUB");
        result.put("note", "4.8.4 stub handler; 4.5 content module not built yet");
        return result;
    }
}
