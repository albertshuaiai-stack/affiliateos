package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class ConversionReadPortImpl implements ConversionReadPort {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final ConversionRepository conversionRepository;

    public ConversionReadPortImpl(ConversionRepository conversionRepository) {
        this.conversionRepository = conversionRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ConversionSnapshot> findById(UUID workspaceId, UUID conversionId) {
        return conversionRepository.findByIdAndWorkspaceId(conversionId, workspaceId).map(this::snapshot);
    }

    @Override
    @Transactional(readOnly = true)
    public ConversionPage listByCampaignLocalDate(
            UUID workspaceId,
            LocalDate from,
            LocalDate to,
            String cursor,
            int limit
    ) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new IllegalArgumentException("from and to are required and from must not be after to");
        }
        int effectiveLimit = limit <= 0 ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        int fetch = effectiveLimit + 1;
        List<Conversion> rows;
        if (cursor == null || cursor.isBlank()) {
            rows = conversionRepository.findPageByCampaignLocalDate(
                    workspaceId, from, to, PageRequest.of(0, fetch));
        } else {
            String[] parts = cursor.trim().split(":");
            if (parts.length != 2) {
                throw new IllegalArgumentException("Invalid cursor.");
            }
            LocalDate afterDate;
            UUID afterId;
            try {
                afterDate = LocalDate.parse(parts[0]);
                afterId = UUID.fromString(parts[1]);
            } catch (RuntimeException exception) {
                throw new IllegalArgumentException("Invalid cursor.");
            }
            rows = conversionRepository.findPageByCampaignLocalDateAfter(
                    workspaceId, from, to, afterDate, afterId, PageRequest.of(0, fetch));
        }
        List<ConversionSnapshot> items = new ArrayList<>();
        for (int index = 0; index < Math.min(rows.size(), effectiveLimit); index++) {
            items.add(snapshot(rows.get(index)));
        }
        boolean hasMore = rows.size() > effectiveLimit;
        String nextCursor = null;
        if (hasMore && !items.isEmpty()) {
            ConversionSnapshot last = items.get(items.size() - 1);
            nextCursor = last.campaignLocalDate() + ":" + last.conversionId();
        }
        return new ConversionPage(items, nextCursor, hasMore);
    }

    private ConversionSnapshot snapshot(Conversion conversion) {
        return new ConversionSnapshot(
                conversion.getWorkspaceId(),
                conversion.getId(),
                conversion.getNetworkAccountId(),
                conversion.getOfferId(),
                conversion.getCampaignId(),
                conversion.getAdgroupId(),
                conversion.getStatus().name(),
                conversion.getConversionTime(),
                conversion.getCampaignLocalDate(),
                conversion.getAmount(),
                conversion.getAmountCurrency(),
                conversion.getCommissionAmount(),
                conversion.getCommissionCurrency(),
                conversion.getAttributionVersion(),
                conversion.getAttributionModelVersion(),
                conversion.getReceivedAt(),
                conversion.isTest(),
                conversion.getMatchStatus().name(),
                conversion.getAttributionLevel().name(),
                conversion.getExternalAccountId(),
                conversion.getExternalCampaignId(),
                conversion.getExternalAdgroupId());
    }
}
