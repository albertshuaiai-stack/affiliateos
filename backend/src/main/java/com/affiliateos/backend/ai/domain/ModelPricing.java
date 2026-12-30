package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Global model price list, versioned by effective date (4.8 §3.3.12; X-02 owner 4.8). */
@Entity
@Table(name = "model_pricing")
public class ModelPricing {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 40)
    private String provider;

    @Column(nullable = false, length = 80)
    private String model;

    @Column(name = "input_per_1k", nullable = false)
    private BigDecimal inputPer1k;

    @Column(name = "output_per_1k", nullable = false)
    private BigDecimal outputPer1k;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "pricing_version", nullable = false, length = 40)
    private String pricingVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ModelPricing() {
    }

    public static ModelPricing create(
            String provider,
            String model,
            BigDecimal inputPer1k,
            BigDecimal outputPer1k,
            String currency,
            LocalDate effectiveFrom,
            String pricingVersion,
            Instant now
    ) {
        if (inputPer1k == null || inputPer1k.signum() < 0 || outputPer1k == null || outputPer1k.signum() < 0) {
            throw new IllegalArgumentException("prices cannot be negative");
        }
        if (currency == null || !currency.matches("^[A-Z]{3}$")) {
            throw new IllegalArgumentException("currency must be an ISO-4217 code");
        }
        ModelPricing pricing = new ModelPricing();
        pricing.provider = DomainChecks.requireText(provider, 40, "provider");
        pricing.model = DomainChecks.requireText(model, 80, "model");
        pricing.inputPer1k = inputPer1k;
        pricing.outputPer1k = outputPer1k;
        pricing.currency = currency;
        pricing.effectiveFrom = effectiveFrom;
        pricing.pricingVersion = DomainChecks.requireText(pricingVersion, 40, "pricingVersion");
        pricing.createdAt = now;
        return pricing;
    }

    public UUID getId() {
        return id;
    }

    public String getProvider() {
        return provider;
    }

    public String getModel() {
        return model;
    }

    public BigDecimal getInputPer1k() {
        return inputPer1k;
    }

    public BigDecimal getOutputPer1k() {
        return outputPer1k;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public String getPricingVersion() {
        return pricingVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
