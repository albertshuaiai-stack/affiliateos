package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class ProgramNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public ProgramNotFoundException() {
        super("The program was not found.");
    }

    @Override
    public String code() {
        return "PROGRAM_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Program not found";
    }
}
