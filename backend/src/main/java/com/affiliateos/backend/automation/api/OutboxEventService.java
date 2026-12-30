package com.affiliateos.backend.automation.api;

import java.util.UUID;

public interface OutboxEventService {

    UUID append(OutboxEvent event);
}
