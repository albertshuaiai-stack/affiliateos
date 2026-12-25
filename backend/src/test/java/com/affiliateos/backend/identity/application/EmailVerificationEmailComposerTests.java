package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EmailVerificationEmailComposerTests {

    private static final String RECIPIENT = "user@example.com";

    private static final String TOKEN = "abc_DEF-123";

    private EmailVerificationProperties properties(String pageUrl) {
        EmailVerificationProperties properties =
                new EmailVerificationProperties();

        properties.setVerificationPageUrl(pageUrl);

        return properties;
    }

    @Test
    void shouldComposeVerificationEmailWithFragmentToken() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties("https://app.example.com/verify-email")
                );

        EmailMessage message = composer.compose(RECIPIENT, TOKEN);

        String expectedUrl =
                "https://app.example.com/verify-email#token=" + TOKEN;

        assertEquals(RECIPIENT, message.recipient());
        assertEquals("Verify your email address", message.subject());
        assertTrue(message.textBody().contains(expectedUrl));
        assertTrue(message.htmlBody().contains(expectedUrl));
        assertTrue(message.htmlBody().contains("href=\""));
    }

    @Test
    void shouldEncodeTokenBeforeAddingItToFragment() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties("https://app.example.com/verify-email")
                );

        EmailMessage message = composer.compose(
                RECIPIENT,
                "token with spaces"
        );

        assertTrue(
                message.textBody().contains(
                        "#token=token%20with%20spaces"
                )
        );
    }

    @Test
    void shouldFailWhenVerificationPageUrlIsNotConfigured() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(properties(""));

        assertThrows(
                IllegalStateException.class,
                () -> composer.compose(RECIPIENT, TOKEN)
        );
    }

    @Test
    void shouldRejectHttpVerificationPageUrl() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties("http://app.example.com/verify-email")
                );

        assertThrows(
                IllegalStateException.class,
                () -> composer.compose(RECIPIENT, TOKEN)
        );
    }

    @Test
    void shouldRejectVerificationPageUrlWithoutHost() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties("https:///verify-email")
                );

        assertThrows(
                IllegalStateException.class,
                () -> composer.compose(RECIPIENT, TOKEN)
        );
    }

    @Test
    void shouldRejectVerificationPageUrlWithUserInfo() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties(
                                "https://trusted.example@attacker.example/verify-email"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                () -> composer.compose(RECIPIENT, TOKEN)
        );
    }

    @Test
    void shouldEncodeHtmlSensitiveTokenCharacters() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties("https://app.example.com/verify-email")
                );

        EmailMessage message = composer.compose(
                RECIPIENT,
                "\"><script>&"
        );

        assertTrue(
                message.textBody().contains(
                        "#token=%22%3E%3Cscript%3E%26"
                )
        );

        assertTrue(
                message.htmlBody().contains(
                        "#token=%22%3E%3Cscript%3E%26"
                )
        );

        assertFalse(message.htmlBody().contains("<script>"));
    }

    @Test
    void shouldRejectVerificationPageUrlWithQuery() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties(
                                "https://app.example.com/verify-email?source=email"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                () -> composer.compose(RECIPIENT, TOKEN)
        );
    }

    @Test
    void shouldRejectVerificationPageUrlWithExistingFragment() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties(
                                "https://app.example.com/verify-email#existing"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                () -> composer.compose(RECIPIENT, TOKEN)
        );
    }

    @Test
    void shouldRejectUnexpectedVerificationPagePath() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties("https://app.example.com/other-page")
                );

        assertThrows(
                IllegalStateException.class,
                () -> composer.compose(RECIPIENT, TOKEN)
        );
    }

    @Test
    void shouldRejectBlankRecipient() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties("https://app.example.com/verify-email")
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> composer.compose(" ", TOKEN)
        );
    }

    @Test
    void shouldRejectBlankToken() {
        EmailVerificationEmailComposer composer =
                new EmailVerificationEmailComposer(
                        properties("https://app.example.com/verify-email")
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> composer.compose(RECIPIENT, " ")
        );
    }
}
