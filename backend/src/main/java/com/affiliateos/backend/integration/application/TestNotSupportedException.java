package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class TestNotSupportedException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public TestNotSupportedException() {
        super("The provider does not support connection tests.");
    }

    @Override
    public String code() {
        return "TEST_NOT_SUPPORTED";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Connection test not supported";
    }
}
