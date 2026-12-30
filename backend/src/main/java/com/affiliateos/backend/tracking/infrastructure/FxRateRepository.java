package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.FxRate;

import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * GLOBAL reference table (not tenant-scoped). Append-only: save only, no
 * update/delete. Price selection: effective_from <= date, fetched_at <= as_of,
 * highest version (4.6 §15.11 A3).
 */
public interface FxRateRepository extends Repository<FxRate, UUID> {

    FxRate save(FxRate fxRate);

    FxRate saveAndFlush(FxRate fxRate);

    Optional<FxRate> findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveFromLessThanEqualAndFetchedAtLessThanEqualOrderByVersionDesc(
            String baseCurrency, String quoteCurrency, LocalDate date, Instant asOf);

    List<FxRate> findAllByBaseCurrencyAndQuoteCurrencyOrderByEffectiveFromDescVersionDesc(
            String baseCurrency, String quoteCurrency);

    boolean existsByBaseCurrencyAndQuoteCurrencyAndEffectiveFromAndVersion(
            String baseCurrency, String quoteCurrency, LocalDate effectiveFrom, int version);
}
