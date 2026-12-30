package com.affiliateos.backend.ai.domain;

/** Five-level operation classification (approval policy §2.1). */
public enum OperationClass {
    READ, PREPARE, LOW_RISK_WRITE, HIGH_RISK_WRITE, FINANCIAL_ACTION
}
