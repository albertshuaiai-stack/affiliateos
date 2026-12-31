package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentToolNotFoundException;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps agent_tools.handler_key to the Java handler. Unregistered keys fail
 * closed with AGENT_TOOL_NOT_FOUND (never an arbitrary call).
 */
public class ToolHandlerRegistry {

    private final Map<String, ToolHandler> handlers;

    public ToolHandlerRegistry(Collection<ToolHandler> handlers) {
        Map<String, ToolHandler> map = new LinkedHashMap<>();
        if (handlers != null) {
            for (ToolHandler handler : handlers) {
                map.put(handler.handlerKey(), handler);
            }
        }
        this.handlers = Map.copyOf(map);
    }

    public ToolHandler require(String handlerKey) {
        ToolHandler handler = handlerKey == null ? null : handlers.get(handlerKey);
        if (handler == null) {
            throw new AgentToolNotFoundException();
        }
        return handler;
    }

    public boolean contains(String handlerKey) {
        return handlerKey != null && handlers.containsKey(handlerKey);
    }

    public List<String> handlerKeys() {
        return List.copyOf(handlers.keySet());
    }
}
