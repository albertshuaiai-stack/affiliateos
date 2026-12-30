package com.affiliateos.backend.automation.application.runtime;

public interface WorkProcessor {

    WorkOutcome process(WorkItem item);
}
