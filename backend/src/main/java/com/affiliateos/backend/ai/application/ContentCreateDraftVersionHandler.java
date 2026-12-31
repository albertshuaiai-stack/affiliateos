package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentToolNotImplementedException;

import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 4.8.4 handler for content.create_draft_version (PREPARE / MEDIUM WRITE, no
 * approval, DRAFT only). Explicit stub: the 4.5 content module does not exist
 * yet, so the call fails with 501 AGENT_TOOL_NOT_IMPLEMENTED instead of
 * pretending success. runtime-spec marks it "supported": false. The real
 * handler (delegating to the 4.5 application service) lands in 4.8.6.
 */
@Component
public class ContentCreateDraftVersionHandler implements ToolHandler {

    @Override
    public String handlerKey() {
        return "content.create_draft_version";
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
