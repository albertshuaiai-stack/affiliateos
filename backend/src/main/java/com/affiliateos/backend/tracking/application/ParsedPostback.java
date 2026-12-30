package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.tracking.domain.ConversionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

/** Normalized platform postback produced by a {@link PostbackAdapter}. */
public record ParsedPostback(
        String externalConversionId,
        ConversionStatus status,
        String rawStatus,
        BigDecimal amount,
        String amountCurrency,
        BigDecimal commissionAmount,
        String commissionCurrency,
        Instant conversionTime,
        String subid,
        String sub2id,
        Map<String, Object> adapterParams
) {
}
