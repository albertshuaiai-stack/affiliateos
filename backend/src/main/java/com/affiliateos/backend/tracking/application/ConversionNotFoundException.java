package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class ConversionNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public ConversionNotFoundException() {
        super("The conversion was not found.");
    }

    @Override
    public String code() {
        return "CONVERSION_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Conversion not found";
    }
}
