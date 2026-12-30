package com.affiliateos.backend.campaign.application;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class LaunchPayloadBuilderTests {

    private final LaunchPayloadBuilder builder = new LaunchPayloadBuilder(JsonMapper.builder().build());

    @Test
    void buildsTemplateFromTrackingUrlWithTrailingUrlParam() {
        String template = builder.buildTrackingTemplate(
                "https://www.bonusarrive.com/link?ad=68953&c=4216&url=", "1234567890");
        assertEquals("https://www.bonusarrive.com/link?ad=68953&c=4216"
                + "&subid={campaignid}_1234567890&sub2id={adgroupid}_{gclid}&url={lpurl}", template);
        assertFalse(template.toLowerCase().contains("{customerid}"));
        assertTrue(template.contains("subid={campaignid}_1234567890"));
    }

    @Test
    void buildsTemplateForUrlsWithoutTrailingUrlParamAndKeepsCustomerConstant() {
        String plain = builder.buildTrackingTemplate("https://track.example/path", "9876543210");
        assertEquals("https://track.example/path?subid={campaignid}_9876543210"
                + "&sub2id={adgroupid}_{gclid}&url={lpurl}", plain);
        String query = builder.buildTrackingTemplate("https://track.example/path?x=1", "9876543210");
        assertEquals("https://track.example/path?x=1&subid={campaignid}_9876543210"
                + "&sub2id={adgroupid}_{gclid}&url={lpurl}", query);
        String amp = builder.buildTrackingTemplate("https://track.example/path?x=1&", "9876543210");
        assertEquals("https://track.example/path?x=1&subid={campaignid}_9876543210"
                + "&sub2id={adgroupid}_{gclid}&url={lpurl}", amp);
        assertNotEquals(
                builder.buildTrackingTemplate("https://track.example/path", "1111111111"),
                builder.buildTrackingTemplate("https://track.example/path", "2222222222"));
    }

    @Test
    void validatesRenderedTemplateAgainstCustomerIdLiteralAndUnknownMacros() {
        String good = builder.buildTrackingTemplate(
                "https://www.bonusarrive.com/link?ad=1&c=2&url=", "1234567890");
        builder.validateRenderedTemplate(good, "1234567890");
        assertThrows(CampaignValidationException.class, () -> builder.validateRenderedTemplate(
                good.replace("1234567890", "{customerId}"), "1234567890"));
        assertThrows(CampaignValidationException.class, () -> builder.validateRenderedTemplate(
                good.replace("1234567890", "9999999999"), "1234567890"));
        assertThrows(CampaignValidationException.class, () -> builder.validateRenderedTemplate(
                "https://x.example/?subid={campaignid}_1234567890", "1234567890"));
        assertThrows(CampaignValidationException.class, () -> builder.validateRenderedTemplate(
                good + "&foo={bar}", "1234567890"));
        assertThrows(CampaignValidationException.class, () -> builder.validateRenderedTemplate(
                "https://x.example/?subid={campaignid}_1234567890&sub2id={adgroupid}_{gclid}&url={lpurl}"
                        .replace("{gclid}", "fixedgclid"), "1234567890"));
        assertThrows(LaunchPayloadIncompleteException.class,
                () -> builder.buildTrackingTemplate("https://x.example/", "abc"));
        assertThrows(LaunchPayloadIncompleteException.class,
                () -> builder.buildTrackingTemplate("  ", "1234567890"));
    }
}
