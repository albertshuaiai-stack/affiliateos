package com.affiliateos.backend.automation.api;

import java.util.Set;

public interface EventSubscriber {

    Set<String> eventTypes();

    void handle(EventEnvelope event);
}
