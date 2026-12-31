package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentToolNotImplementedException;

import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 4.8.4 handler for content.get_asset_context (READ). Explicit stub until the
 * 4.5 content module exposes the asset-context application service: the call
 * fails with 501 AGENT_TOOL_NOT_IMPLEMENTED (runtime-spec "supported": false).
 */
@Component
public class ContentGetAssetContextHandler implements ToolHandler {

    @Override
    public String handlerKey() {
        return "content.get_asset_context";
    }

    @Override
    public boolean implemented() {
        return false;
    }

    @Override
    public Map<String, Object> execute(ToolCallContext context, Map<String, Object> arguments) {
        throw new AgentToolNotImplementedException();
    }
}
