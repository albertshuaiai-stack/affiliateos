package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class EmailOutboxSchedulerTests {

    @Test
    void shouldInvokeDispatcherOnceWhenDispatched() {
        EmailOutboxDispatcher dispatcher =
                mock(EmailOutboxDispatcher.class);

        EmailOutboxScheduler scheduler =
                new EmailOutboxScheduler(dispatcher);

        scheduler.dispatch();

        verify(dispatcher).dispatchOnce();
    }

    @Test
    void shouldRejectNullDispatcher() {
        org.junit.jupiter.api.Assertions.assertThrows(
                NullPointerException.class,
                () -> new EmailOutboxScheduler(null)
        );
    }
}
