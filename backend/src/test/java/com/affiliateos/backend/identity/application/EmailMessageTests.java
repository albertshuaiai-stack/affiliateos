package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EmailMessageTests {

    @Test
    void shouldCreateValidEmailMessage() {
        EmailMessage message = new EmailMessage(
                "recipient@example.com",
                "Verify your email",
                "Please verify your email address.",
                "<p>Please verify your email address.</p>"
        );

        assertEquals("recipient@example.com", message.recipient());
        assertEquals("Verify your email", message.subject());
        assertEquals("Please verify your email address.", message.textBody());
        assertEquals("<p>Please verify your email address.</p>", message.htmlBody());
    }

    @Test
    void shouldAllowNullHtmlBody() {
        EmailMessage message = new EmailMessage(
                "recipient@example.com",
                "Subject",
                "Plain text body",
                null
        );

        assertNull(message.htmlBody());
    }

    @Test
    void shouldRejectNullRecipient() {
        assertThrows(
                NullPointerException.class,
                () -> new EmailMessage(null, "Subject", "Body", null)
        );
    }

    @Test
    void shouldRejectBlankRecipient() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EmailMessage("  ", "Subject", "Body", null)
        );
    }

    @Test
    void shouldRejectNullSubject() {
        assertThrows(
                NullPointerException.class,
                () -> new EmailMessage("recipient@example.com", null, "Body", null)
        );
    }

    @Test
    void shouldRejectBlankSubject() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EmailMessage("recipient@example.com", " ", "Body", null)
        );
    }

    @Test
    void shouldRejectNullTextBody() {
        assertThrows(
                NullPointerException.class,
                () -> new EmailMessage("recipient@example.com", "Subject", null, null)
        );
    }

    @Test
    void shouldRejectBlankTextBody() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EmailMessage("recipient@example.com", "Subject", "  ", null)
        );
    }
}
