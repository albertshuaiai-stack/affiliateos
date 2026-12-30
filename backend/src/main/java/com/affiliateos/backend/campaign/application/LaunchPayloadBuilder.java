package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.affiliate.api.AffiliateOfferLookup;
import com.affiliateos.backend.campaign.domain.AdGroup;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the ads_front launch payload and the tracking template (R3-01-A):
 * subid={campaignid}_<customerId digits>, sub2id={adgroupid}_{gclid}, url={lpurl};
 * finalUrl = offer.landing_url. The literal "{customerId}" placeholder must never
 * appear in the rendered template (only Google ValueTrack macros are allowed).
 */
@Component
public class LaunchPayloadBuilder {

    public static final String TRAFFIC_SOURCE = "GOOGLE_ADS";
    private static final String SUBID_PREFIX = "subid={campaignid}_";
    private static final String SUB2ID = "sub2id={adgroupid}_{gclid}";
    private static final String LPURL = "url={lpurl}";

    private final JsonMapper jsonMapper;

    public LaunchPayloadBuilder(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public Map<String, Object> buildCreateCampaignPayload(
            Campaign campaign,
            List<AdGroup> adGroups,
            AffiliateOfferLookup.OfferSnapshot offer,
            TrafficSourceAccount account
    ) {
        if (offer == null) {
            throw new CampaignOfferNotFoundException();
        }
        if ("ARCHIVED".equals(offer.status())) {
            throw new CampaignValidationException("offer is archived.");
        }
        if (offer.landingUrl() == null || offer.landingUrl().isBlank()
                || offer.trackingUrl() == null || offer.trackingUrl().isBlank()) {
            throw new LaunchPayloadIncompleteException();
        }
        if (account == null || account.getStatus() != com.affiliateos.backend.campaign.domain.TrafficSourceAccountStatus.ACTIVE) {
            throw new LaunchPayloadIncompleteException();
        }
        if (!TRAFFIC_SOURCE.equals(account.getTrafficSource())) {
            throw new LaunchPayloadIncompleteException();
        }
        String customerId = account.getExternalAccountId();
        if (customerId == null || !customerId.matches("^[0-9]{4,33}$")) {
            throw new LaunchPayloadIncompleteException();
        }
        List<AdGroup> usableGroups = adGroups == null ? List.of() : adGroups.stream()
                .filter(group -> group.getStatus() != com.affiliateos.backend.campaign.domain.AdGroupStatus.ARCHIVED)
                .toList();
        if (usableGroups.isEmpty()) {
            throw new LaunchPayloadIncompleteException();
        }
        String finalUrl = offer.landingUrl().trim();
        String trackingTemplate = buildTrackingTemplate(offer.trackingUrl(), customerId);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", "CREATE_CAMPAIGN");
        payload.put("trafficSource", TRAFFIC_SOURCE);
        payload.put("campaignId", campaign.getId().toString());
        payload.put("customerId", customerId);
        Map<String, Object> attribution = new LinkedHashMap<>();
        attribution.put("subid", "{campaignid}_" + customerId);
        attribution.put("sub2id", "{adgroupid}_{gclid}");
        payload.put("attributionParams", attribution);
        payload.put("finalUrl", finalUrl);
        payload.put("trackingTemplate", trackingTemplate);
        Map<String, Object> campaignInfo = new LinkedHashMap<>();
        campaignInfo.put("name", campaign.getName());
        campaignInfo.put("code", campaign.getCode());
        campaignInfo.put("country", campaign.getCountry());
        campaignInfo.put("language", campaign.getLanguage());
        campaignInfo.put("dailyBudget", campaign.getDailyBudget());
        campaignInfo.put("budgetCurrency", campaign.getBudgetCurrency());
        campaignInfo.put("targetType", campaign.getTargetType().name());
        campaignInfo.put("targetValue", campaign.getTargetValue());
        campaignInfo.put("startDate", campaign.getStartDate() == null ? null : campaign.getStartDate().toString());
        campaignInfo.put("endDate", campaign.getEndDate() == null ? null : campaign.getEndDate().toString());
        campaignInfo.put("autoTagging", campaign.isAutoTagging());
        payload.put("campaign", campaignInfo);
        Map<String, Object> offerInfo = new LinkedHashMap<>();
        offerInfo.put("offerId", offer.offerId().toString());
        offerInfo.put("name", offer.name());
        offerInfo.put("externalOfferId", offer.externalOfferId());
        offerInfo.put("landingUrl", offer.landingUrl());
        offerInfo.put("trackingUrl", offer.trackingUrl());
        offerInfo.put("networkCode", offer.networkCode());
        offerInfo.put("accountExternalAccountId", offer.accountExternalAccountId());
        payload.put("offer", offerInfo);
        List<Map<String, Object>> groupList = new ArrayList<>();
        for (AdGroup group : usableGroups) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("adGroupId", group.getId().toString());
            entry.put("name", group.getName());
            groupList.add(entry);
        }
        payload.put("adGroups", groupList);
        payload.put("autoTagging", campaign.isAutoTagging());
        return payload;
    }

    public String buildTrackingTemplate(String trackingUrl, String customerIdDigits) {
        if (trackingUrl == null || trackingUrl.isBlank()) {
            throw new LaunchPayloadIncompleteException();
        }
        if (customerIdDigits == null || !customerIdDigits.matches("^[0-9]{4,33}$")) {
            throw new LaunchPayloadIncompleteException();
        }
        String base = trackingUrl.trim();
        if (base.length() >= 4 && base.toLowerCase(Locale.ROOT).endsWith("url=")) {
            base = base.substring(0, base.length() - 4);
        }
        String separator;
        if (base.endsWith("?") || base.endsWith("&")) {
            separator = "";
        } else if (base.contains("?")) {
            separator = "&";
        } else {
            separator = "?";
        }
        String template = base + separator
                + SUBID_PREFIX + customerIdDigits + "&" + SUB2ID + "&" + LPURL;
        validateRenderedTemplate(template, customerIdDigits);
        return template;
    }

    /**
     * R3-01-A checks: no "{customerId}" literal; only Google ValueTrack macros
     * ({campaignid}, {adgroupid}, {gclid}, {lpurl}) may remain in braces; the
     * subid must embed the account's numeric customer id constant.
     */
    public void validateRenderedTemplate(String template, String customerIdDigits) {
        if (template == null || template.isBlank() || template.length() > 2048) {
            throw new CampaignValidationException("trackingTemplate must be non-blank and at most 2048 characters.");
        }
        if (template.toLowerCase(Locale.ROOT).contains("{customerid}")) {
            throw new CampaignValidationException("trackingTemplate must not contain the {customerId} placeholder.");
        }
        if (!template.contains(SUBID_PREFIX + customerIdDigits)) {
            throw new CampaignValidationException("trackingTemplate must render subid={campaignid}_<customerId digits>.");
        }
        if (!template.contains(SUB2ID)) {
            throw new CampaignValidationException("trackingTemplate must contain sub2id={adgroupid}_{gclid}.");
        }
        if (!template.contains("{lpurl}")) {
            throw new CampaignValidationException("trackingTemplate must contain the {lpurl} macro.");
        }
        String stripped = template
                .replace("{campaignid}", "").replace("{adgroupid}", "")
                .replace("{gclid}", "").replace("{lpurl}", "");
        if (stripped.contains("{") || stripped.contains("}")) {
            throw new CampaignValidationException("trackingTemplate contains unsupported placeholders.");
        }
    }

    public String digest(Map<String, Object> payload) {
        try {
            return IntegrationTokens.sha256Hex(jsonMapper.writeValueAsString(canonicalize(payload)));
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Unable to serialize launch payload", exception);
        }
    }

    /**
     * Canonical form: object keys sorted lexicographically at every nesting level
     * (array order preserved), so the digest does not depend on map insertion order.
     */
    private static Object canonicalize(Object value) {
        if (value instanceof Map<?, ?> map) {
            java.util.Map<String, Object> sorted = new java.util.TreeMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                sorted.put(String.valueOf(entry.getKey()), canonicalize(entry.getValue()));
            }
            return sorted;
        }
        if (value instanceof java.util.List<?> list) {
            java.util.List<Object> sorted = new java.util.ArrayList<>();
            for (Object item : list) {
                sorted.add(canonicalize(item));
            }
            return sorted;
        }
        return value;
    }
}
