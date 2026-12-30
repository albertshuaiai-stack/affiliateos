package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.EventEnvelope;
import com.affiliateos.backend.automation.api.EventSubscriber;
import com.affiliateos.backend.automation.application.runtime.WorkItem;
import com.affiliateos.backend.automation.application.runtime.WorkOutcome;
import com.affiliateos.backend.automation.application.runtime.WorkProcessor;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

@Component
public class OutboxWorkProcessor implements WorkProcessor {

    private final EventSubscriberRegistry subscriberRegistry;
    private final JsonMapper jsonMapper;

    public OutboxWorkProcessor(EventSubscriberRegistry subscriberRegistry, JsonMapper jsonMapper) {
        this.subscriberRegistry = subscriberRegistry;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public WorkOutcome process(WorkItem item) {
        JsonNode payload = item.input() == null ? jsonMapper.createObjectNode() : item.input();
        EventEnvelope envelope = new EventEnvelope(
                item.id(), item.type(), item.workspaceId(), payload, item.occurredAt());
        List<EventSubscriber> subscribers = subscriberRegistry.subscribersFor(item.type());
        for (EventSubscriber subscriber : subscribers) {
            try {
                subscriber.handle(envelope);
            } catch (RuntimeException | Error exception) {
                return WorkOutcome.failure(
                        "TRANSIENT_FAILURE", true,
                        "Event subscriber failed (" + exception.getClass().getSimpleName() + ")");
            }
        }
        return WorkOutcome.success(Map.of("subscribers", (long) subscribers.size()));
    }
}
