package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class TaskRunNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public TaskRunNotFoundException() {
        super("The task run was not found.");
    }

    @Override
    public String code() {
        return "TASK_RUN_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Task run not found";
    }
}
