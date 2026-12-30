package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.EventEnvelope;
import com.affiliateos.backend.automation.api.EventSubscriber;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EventSubscriberRegistryTests {

    static class ZetaSubscriber implements EventSubscriber {
        @Override
        public Set<String> eventTypes() {
            return Set.of("tracking.conversion.created", "tracking.conversion.status_changed");
        }

        @Override
        public void handle(EventEnvelope event) {
        }
    }

    static class AlphaSubscriber implements EventSubscriber {
        @Override
        public Set<String> eventTypes() {
            return Set.of("tracking.conversion.created");
        }

        @Override
        public void handle(EventEnvelope event) {
        }
    }

    static class BlankSubscriber implements EventSubscriber {
        @Override
        public Set<String> eventTypes() {
            return Set.of("  ");
        }

        @Override
        public void handle(EventEnvelope event) {
        }
    }

    static class EmptySubscriber implements EventSubscriber {
        @Override
        public Set<String> eventTypes() {
            return Set.of();
        }

        @Override
        public void handle(EventEnvelope event) {
        }
    }

    static class NullSubscriber implements EventSubscriber {
        @Override
        public Set<String> eventTypes() {
            return null;
        }

        @Override
        public void handle(EventEnvelope event) {
        }
    }

    @Test
    void groupsSubscribersByEventTypeInDeterministicOrder() {
        EventSubscriberRegistry registry = new EventSubscriberRegistry(List.of(new ZetaSubscriber(), new AlphaSubscriber()));
        List<EventSubscriber> created = registry.subscribersFor("tracking.conversion.created");
        assertEquals(2, created.size());
        assertInstanceOf(AlphaSubscriber.class, created.get(0));
        assertInstanceOf(ZetaSubscriber.class, created.get(1));
        assertEquals(1, registry.subscribersFor("tracking.conversion.status_changed").size());
        assertTrue(registry.subscribersFor("unknown.event.type").isEmpty());
        assertEquals(Set.of("tracking.conversion.created", "tracking.conversion.status_changed"), registry.eventTypes());
    }

    @Test
    void acceptsEmptyAndNullSubscriberLists() {
        assertTrue(new EventSubscriberRegistry(List.of()).eventTypes().isEmpty());
        assertTrue(new EventSubscriberRegistry(null).eventTypes().isEmpty());
    }

    @Test
    void rejectsInvalidSubscribers() {
        assertThrows(IllegalStateException.class, () -> new EventSubscriberRegistry(List.of(new EmptySubscriber())));
        assertThrows(IllegalStateException.class, () -> new EventSubscriberRegistry(List.of(new NullSubscriber())));
        assertThrows(IllegalStateException.class, () -> new EventSubscriberRegistry(List.of(new BlankSubscriber())));
        java.util.List<EventSubscriber> withNull = new java.util.ArrayList<>();
        withNull.add(null);
        assertThrows(IllegalStateException.class, () -> new EventSubscriberRegistry(withNull));
    }
}
