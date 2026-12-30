package com.affiliateos.backend.tracking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * GLOBAL reference table (no workspace_id), append-only: a price change is a new
 * version/row. Selection rule (4.6 §15.11 A3): effective_from <= date and
 * fetched_at <= as_of, highest version. No mutators.
 */
@Entity
@Table(name = "fx_rates")
public class FxRate {

    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "base_currency", nullable = false, length = 3)
    private String baseCurrency;

    @Column(name = "quote_currency", nullable = false, length = 3)
    private String quoteCurrency;

    @Column(name = "rate", nullable = false)
    private BigDecimal rate;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 40)
    private FxSource source;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FxRate() {
    }

    public static FxRate create(
            String baseCurrency,
            String quoteCurrency,
            BigDecimal rate,
            LocalDate effectiveFrom,
            int version,
            Instant fetchedAt,
            FxSource source,
            UUID createdBy,
            Instant now
    ) {
        FxRate fx = new FxRate();
        fx.baseCurrency = normalizeCurrency(baseCurrency, "baseCurrency");
        fx.quoteCurrency = normalizeCurrency(quoteCurrency, "quoteCurrency");
        if (fx.baseCurrency.equals(fx.quoteCurrency)) {
            throw new IllegalArgumentException("baseCurrency and quoteCurrency must differ");
        }
        if (rate == null || rate.signum() <= 0 || rate.scale() > 8) {
            throw new IllegalArgumentException("rate must be positive with at most 8 decimals");
        }
        fx.rate = rate;
        fx.effectiveFrom = Objects.requireNonNull(effectiveFrom, "effectiveFrom cannot be null");
        if (version < 1) {
            throw new IllegalArgumentException("version must be >= 1");
        }
        fx.version = version;
        fx.fetchedAt = Objects.requireNonNull(fetchedAt, "fetchedAt cannot be null");
        fx.source = Objects.requireNonNull(source, "source cannot be null");
        fx.createdBy = createdBy;
        fx.createdAt = now == null ? Instant.now() : now;
        return fx;
    }

    private static String normalizeCurrency(String value, String field) {
        if (value == null || !CURRENCY.matcher(value.trim().toUpperCase(Locale.ROOT)).matches()) {
            throw new IllegalArgumentException(field + " must be an ISO-4217 code");
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    public UUID getId() {
        return id;
    }

    public String getBaseCurrency() {
        return baseCurrency;
    }

    public String getQuoteCurrency() {
        return quoteCurrency;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public int getVersion() {
        return version;
    }

    public Instant getFetchedAt() {
        return fetchedAt;
    }

    public FxSource getSource() {
        return source;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
