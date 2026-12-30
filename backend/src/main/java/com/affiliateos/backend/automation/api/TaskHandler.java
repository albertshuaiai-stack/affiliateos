package com.affiliateos.backend.automation.api;

import tools.jackson.databind.JsonNode;

public interface TaskHandler {

    TaskDescriptor descriptor();

    TaskResult execute(TaskContext context);

    default void validateConfig(JsonNode config) {
    }
}
