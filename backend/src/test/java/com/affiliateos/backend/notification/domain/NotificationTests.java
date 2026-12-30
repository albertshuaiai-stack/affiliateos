package com.affiliateos.backend.notification.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NotificationTests {

    private static final Instant T0 = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-30T10:05:00Z");

    private Notification notification() {
        return new Notification(
                UUID.randomUUID(),
                UUID.randomUUID(),
                NotificationCategory.WORKSPACE,
                "INVITATION_ACCEPTED",
                NotificationSeverity.INFO,
                "Title",
                "Body",
                Map.of("workspaceName", "Acme"),
                true,
                null,
                null
        );
    }

    @Test
    void shouldMarkReadOnceAndBeIdempotent() {
        Notification notification = notification();
        assertEquals(NotificationStatus.UNREAD, notification.getStatus());

        notification.markRead(T0);
        assertEquals(NotificationStatus.READ, notification.getStatus());
        assertEquals(T0, notification.getReadAt());
        assertNull(notification.getArchivedAt());

        notification.markRead(T1);
        assertEquals(NotificationStatus.READ, notification.getStatus());
        assertEquals(T0, notification.getReadAt());
    }

    @Test
    void shouldArchiveFromUnreadOrReadAndBeIdempotent() {
        Notification unread = notification();
        unread.archive(T0);
        assertEquals(NotificationStatus.ARCHIVED, unread.getStatus());
        assertNotNull(unread.getArchivedAt());

        Notification read = notification();
        read.markRead(T0);
        read.archive(T1);
        assertEquals(NotificationStatus.ARCHIVED, read.getStatus());
        assertEquals(T0, read.getReadAt());
        assertEquals(T1, read.getArchivedAt());

        Instant archivedAt = read.getArchivedAt();
        read.archive(T1.plusSeconds(60));
        assertEquals(archivedAt, read.getArchivedAt());
    }

    @Test
    void shouldRejectMarkReadOnArchivedNotification() {
        Notification notification = notification();
        notification.archive(T0);
        assertThrows(IllegalStateException.class, () -> notification.markRead(T1));
        assertEquals(NotificationStatus.ARCHIVED, notification.getStatus());
        assertNull(notification.getReadAt());
    }
}
