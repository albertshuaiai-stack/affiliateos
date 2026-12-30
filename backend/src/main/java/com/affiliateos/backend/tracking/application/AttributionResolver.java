package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.campaign.api.CampaignMappingLookup;
import com.affiliateos.backend.campaign.api.CampaignMappingLookup.MappingSnapshot;
import com.affiliateos.backend.campaign.api.TrafficSourceAccountLookup;
import com.affiliateos.backend.campaign.api.TrafficSourceAccountLookup.AccountSnapshot;
import com.affiliateos.backend.tracking.domain.AttributionLevel;
import com.affiliateos.backend.tracking.domain.AttributionStatus;
import com.affiliateos.backend.tracking.domain.MatchStatus;
import com.affiliateos.backend.tracking.domain.QualitySeverity;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * R3-01 attribution resolution (4.6 §15.12):
 * - customer id comes from subid and is only an account scope key (token is auth);
 * - mapping lookup MUST include customer_id; never fall back to another account;
 * - no implicit single-account guessing: malformed/missing customer -> UNMATCHED;
 * - adgroup-level hit -> CLICK (gclid present) / ADGROUP (gclid missing);
 * - campaign-level hit -> CAMPAIGN/PARTIAL;
 * - multiple candidate rows for the same key -> AMBIGUOUS (not attributed);
 * - archived mappings still resolve (historical attribution).
 */
@Component
public class AttributionResolver {

    public static final String TRAFFIC_SOURCE_GOOGLE_ADS = "GOOGLE_ADS";
    public static final String RULE_VERSION = "R3-01-v1";
    public static final String MODEL_VERSION = "v1";

    public record QualityIssue(String code, QualitySeverity severity, String message) {
    }

    public record Resolution(
            MatchStatus matchStatus,
            AttributionLevel level,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            String externalClickId,
            UUID campaignId,
            UUID adgroupId,
            UUID offerId,
            String accountTimezone,
            List<QualityIssue> qualityIssues
    ) {
        public boolean attributed() {
            return matchStatus == MatchStatus.MATCHED && level != AttributionLevel.NONE;
        }

        public AttributionStatus attributionStatus() {
            if (matchStatus == MatchStatus.AMBIGUOUS) {
                return AttributionStatus.AMBIGUOUS;
            }
            if (!attributed()) {
                return AttributionStatus.UNMATCHED;
            }
            return level == AttributionLevel.CAMPAIGN ? AttributionStatus.PARTIAL : AttributionStatus.ATTRIBUTED;
        }
    }

    private final CampaignMappingLookup mappingLookup;
    private final TrafficSourceAccountLookup accountLookup;

    public AttributionResolver(CampaignMappingLookup mappingLookup, TrafficSourceAccountLookup accountLookup) {
        this.mappingLookup = mappingLookup;
        this.accountLookup = accountLookup;
    }

    public Resolution resolve(UUID workspaceId, String subidRaw, String sub2idRaw) {
        List<QualityIssue> issues = new ArrayList<>();
        Optional<SubidParser.Subid> parsedSubid = SubidParser.parseSubid(subidRaw);
        if (parsedSubid.isEmpty()) {
            issues.add(new QualityIssue("PARAM_FORMAT_INVALID", QualitySeverity.WARN,
                    "subid is missing or malformed"));
            return new Resolution(MatchStatus.UNMATCHED, AttributionLevel.NONE, "", "", "", null,
                    null, null, null, null, issues);
        }
        String campaignExt = parsedSubid.get().campaignId();
        String customer = parsedSubid.get().customerId();
        String adgroupExt = "";
        String clickId = null;
        Optional<SubidParser.Sub2id> parsedSub2id = SubidParser.parseSub2id(sub2idRaw);
        if (parsedSub2id.isPresent()) {
            adgroupExt = parsedSub2id.get().adGroupId();
            clickId = parsedSub2id.get().clickId();
            if (parsedSub2id.get().gclidRejected()) {
                issues.add(new QualityIssue("PARAM_FORMAT_INVALID", QualitySeverity.WARN,
                        "sub2id gclid is malformed; attribution degraded"));
            }
        } else if (sub2idRaw != null && !sub2idRaw.isBlank()) {
            issues.add(new QualityIssue("PARAM_FORMAT_INVALID", QualitySeverity.WARN,
                    "sub2id is malformed; attribution degraded to campaign level"));
        }

        Optional<AccountSnapshot> accountOpt =
                accountLookup.findAccount(workspaceId, TRAFFIC_SOURCE_GOOGLE_ADS, customer);
        if (accountOpt.isEmpty()) {
            issues.add(new QualityIssue("CUSTOMER_UNKNOWN", QualitySeverity.WARN,
                    "customer id is not a registered account in this workspace"));
            return unmatched(issues, customer, campaignExt, adgroupExt, clickId);
        }
        AccountSnapshot account = accountOpt.get();
        if (!"ACTIVE".equals(account.status())) {
            issues.add(new QualityIssue("ACCOUNT_DISABLED", QualitySeverity.WARN,
                    "traffic source account is not active; conversion is not attributed"));
            return unmatched(issues, customer, campaignExt, adgroupExt, clickId);
        }
        String timezone = account.timezone();

        if (!adgroupExt.isEmpty()) {
            List<MappingSnapshot> rows = adgroupLevelRows(
                    mappingLookup.findMappings(workspaceId, TRAFFIC_SOURCE_GOOGLE_ADS, customer, campaignExt, adgroupExt));
            if (rows.size() == 1) {
                MappingSnapshot mapping = rows.get(0);
                AttributionLevel level = clickId != null ? AttributionLevel.CLICK : AttributionLevel.ADGROUP;
                if (clickId == null) {
                    issues.add(new QualityIssue("GCLID_MISSING", QualitySeverity.WARN,
                            "gclid is missing; attribution degraded"));
                }
                return new Resolution(MatchStatus.MATCHED, level, customer, campaignExt, adgroupExt, clickId,
                        mapping.campaignId(), mapping.adgroupId(), mapping.offerId(), timezone, issues);
            }
            if (rows.size() > 1) {
                issues.add(new QualityIssue("ATTRIBUTION_AMBIGUOUS", QualitySeverity.ERROR,
                        "multiple mappings match the same adgroup-level key"));
                return new Resolution(MatchStatus.AMBIGUOUS, AttributionLevel.NONE, customer, campaignExt,
                        adgroupExt, clickId, null, null, null, null, issues);
            }
        }

        List<MappingSnapshot> campaignRows = campaignLevelRows(
                mappingLookup.findMappings(workspaceId, TRAFFIC_SOURCE_GOOGLE_ADS, customer, campaignExt, ""));
        if (campaignRows.size() == 1) {
            MappingSnapshot mapping = campaignRows.get(0);
            if (clickId == null) {
                issues.add(new QualityIssue("GCLID_MISSING", QualitySeverity.WARN,
                        "gclid is missing; attribution degraded to campaign level"));
            }
            return new Resolution(MatchStatus.MATCHED, AttributionLevel.CAMPAIGN, customer, campaignExt,
                    adgroupExt, clickId, mapping.campaignId(), null, mapping.offerId(), timezone, issues);
        }
        if (campaignRows.size() > 1) {
            issues.add(new QualityIssue("ATTRIBUTION_AMBIGUOUS", QualitySeverity.ERROR,
                    "multiple mappings match the same campaign-level key"));
            return new Resolution(MatchStatus.AMBIGUOUS, AttributionLevel.NONE, customer, campaignExt,
                    adgroupExt, clickId, null, null, null, null, issues);
        }

        boolean otherAccount = mappingLookup.existsMappingForOtherAccount(
                workspaceId, TRAFFIC_SOURCE_GOOGLE_ADS, campaignExt, adgroupExt, customer)
                || mappingLookup.existsMappingForOtherAccount(
                        workspaceId, TRAFFIC_SOURCE_GOOGLE_ADS, campaignExt, "", customer);
        if (otherAccount) {
            issues.add(new QualityIssue("CUSTOMER_NOT_MAPPED", QualitySeverity.WARN,
                    "no mapping under this customer (another account has the same key); no fallback"));
        } else {
            issues.add(new QualityIssue("MAPPING_MISSING", QualitySeverity.WARN,
                    "no mapping for the external campaign/adgroup under this customer"));
        }
        return new Resolution(MatchStatus.UNMATCHED, AttributionLevel.NONE, customer, campaignExt, adgroupExt,
                clickId, null, null, null, timezone, issues);
    }

    private static Resolution unmatched(
            List<QualityIssue> issues,
            String customer,
            String campaignExt,
            String adgroupExt,
            String clickId
    ) {
        return new Resolution(MatchStatus.UNMATCHED, AttributionLevel.NONE, customer, campaignExt, adgroupExt,
                clickId, null, null, null, null, issues);
    }

    private static List<MappingSnapshot> adgroupLevelRows(List<MappingSnapshot> rows) {
        return rows.stream()
                .filter(mapping -> mapping.externalAdId() == null || mapping.externalAdId().isEmpty())
                .toList();
    }

    private static List<MappingSnapshot> campaignLevelRows(List<MappingSnapshot> rows) {
        return rows.stream()
                .filter(mapping -> mapping.externalAdgroupId() == null || mapping.externalAdgroupId().isEmpty())
                .filter(mapping -> mapping.externalAdId() == null || mapping.externalAdId().isEmpty())
                .toList();
    }
}
