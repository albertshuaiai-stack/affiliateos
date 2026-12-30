package com.affiliateos.backend.tracking.domain;

public enum AttributionStatus {
    ATTRIBUTED,
    PARTIAL,
    UNMATCHED,
    AMBIGUOUS;

    public boolean isMatched() {
        return this == ATTRIBUTED || this == PARTIAL;
    }
}
