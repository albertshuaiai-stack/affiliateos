package com.affiliateos.backend.notification.application;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TemplateRendererTests {

    private final TemplateRenderer renderer = new TemplateRenderer();

    @Test
    void shouldRenderWhitelistedScalarVariables() {
        String rendered = renderer.render(
                "Hello {name}, you have {count} items for {workspace}.",
                List.of("name", "count", "workspace"),
                Map.of("name", "Ada", "count", 3, "workspace", "Acme")
        );
        assertEquals("Hello Ada, you have 3 items for Acme.", rendered);
    }

    @Test
    void shouldEscapeHtmlInSubstitutedValues() {
        String rendered = renderer.render(
                "<p>{name}</p>",
                List.of("name"),
                Map.of("name", "<script>alert(\"x\")</script>&'")
        );
        assertEquals(
                "<p>&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt;&amp;&#39;</p>",
                rendered
        );
    }

    @Test
    void shouldRejectMissingUnknownOrNonScalarVariables() {
        assertThrows(NotificationValidationException.class,
                () -> renderer.render("{name}", List.of("name"), Map.of()));
        assertThrows(NotificationValidationException.class,
                () -> renderer.render("{name}", List.of("name"),
                        Map.of("name", "a", "other", "b")));
        assertThrows(NotificationValidationException.class,
                () -> renderer.render("{name}", List.of("name"),
                        Map.of("name", List.of("a"))));
        assertThrows(NotificationValidationException.class,
                () -> renderer.render("{other}", List.of("name"),
                        Map.of("name", "a")));
        assertThrows(NotificationValidationException.class,
                () -> renderer.render(null, List.of("name"), Map.of("name", "a")));
    }
}
