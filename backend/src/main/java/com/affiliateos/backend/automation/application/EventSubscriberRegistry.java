package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.EventSubscriber;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class EventSubscriberRegistry {

    private final Map<String, List<EventSubscriber>> subscribersByType;

    public EventSubscriberRegistry(List<EventSubscriber> subscribers) {
        Map<String, List<EventSubscriber>> grouped = new LinkedHashMap<>();
        if (subscribers != null) {
            List<EventSubscriber> sorted = new ArrayList<>(subscribers);
            sorted.sort(Comparator.comparing(subscriber -> subscriber.getClass().getName()));
            for (EventSubscriber subscriber : sorted) {
                if (subscriber == null) {
                    throw new IllegalStateException("Event subscriber bean must not be null");
                }
                Set<String> eventTypes = subscriber.eventTypes();
                if (eventTypes == null || eventTypes.isEmpty()) {
                    throw new IllegalStateException("Event subscriber " + subscriber.getClass().getName()
                            + " must declare at least one event type");
                }
                for (String eventType : eventTypes) {
                    if (eventType == null || eventType.isBlank()) {
                        throw new IllegalStateException("Event subscriber " + subscriber.getClass().getName()
                                + " declares a blank event type");
                    }
                    grouped.computeIfAbsent(eventType, key -> new ArrayList<>()).add(subscriber);
                }
            }
        }
        Map<String, List<EventSubscriber>> immutable = new LinkedHashMap<>();
        grouped.forEach((key, value) -> immutable.put(key, List.copyOf(value)));
        this.subscribersByType = Collections.unmodifiableMap(immutable);
    }

    public List<EventSubscriber> subscribersFor(String eventType) {
        return subscribersByType.getOrDefault(eventType, List.of());
    }

    public Set<String> eventTypes() {
        return subscribersByType.keySet();
    }
}
