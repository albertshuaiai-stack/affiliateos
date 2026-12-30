package com.affiliateos.backend.automation.application.runtime;

import java.util.Map;

public record WorkOutcome(
        OutcomeKind kind,
        String errorCode,
        String errorSummary,
        boolean retryable,
        Map<String, Object> outputSummary
) {
    public enum OutcomeKind {
        SUCCEEDED,
        SKIPPED,
        FAILED
    }

    public static WorkOutcome success(Map<String, Object> outputSummary) {
        return new WorkOutcome(OutcomeKind.SUCCEEDED, null, null, false, outputSummary);
    }

    public static WorkOutcome skipped(Map<String, Object> outputSummary) {
        return new WorkOutcome(OutcomeKind.SKIPPED, null, null, false, outputSummary);
    }

    public static WorkOutcome failure(String errorCode, boolean retryable, String errorSummary) {
        return new WorkOutcome(OutcomeKind.FAILED, errorCode, errorSummary, retryable, null);
    }

    public boolean isSuccess() {
        return kind != OutcomeKind.FAILED;
    }
}
