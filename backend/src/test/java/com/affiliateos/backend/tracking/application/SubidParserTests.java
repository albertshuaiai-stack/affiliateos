package com.affiliateos.backend.tracking.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SubidParserTests {

    @Test
    void parsesR301SubidWithTrailingUnderscoreSplit() {
        var subid = SubidParser.parseSubid("111_1234567890").orElseThrow();
        assertEquals("111", subid.campaignId());
        assertEquals("1234567890", subid.customerId());
        assertEquals("1", SubidParser.parseSubid("1_1234").orElseThrow().campaignId());
        assertEquals("1234", SubidParser.parseSubid("  111_1234  ").orElseThrow().customerId());
    }

    @Test
    void rejectsMalformedSubidNeverGuessesSingleAccount() {
        for (String raw : new String[]{null, "", "   ", "111", "111_", "_1234567890", "111_123_456",
                "111_abc", "abc_1234567890", "111_123", "111_1234567890123456789012345678901234",
                "111_1234567890123456789012345678901234", "11 1_1234567890", "111_1234567890_"}) {
            assertTrue(SubidParser.parseSubid(raw).isEmpty(), "should reject: " + raw);
        }
        StringBuilder longCampaign = new StringBuilder();
        longCampaign.append("1".repeat(66)).append("_1234567890");
        assertTrue(SubidParser.parseSubid(longCampaign.toString()).isEmpty());
        assertTrue(SubidParser.parseSubid("111_" + "1".repeat(400)).isEmpty());
    }

    @Test
    void parsesSub2idSplittingAtFirstUnderscoreAndKeepsGclidUnderscores() {
        var sub2id = SubidParser.parseSub2id("222_Cj0_x").orElseThrow();
        assertEquals("222", sub2id.adGroupId());
        assertEquals("Cj0_x", sub2id.clickId());
        assertTrue(sub2id.hasGclid());
        assertFalse(sub2id.gclidRejected());
        assertEquals("Cj0KCQ-AbC", SubidParser.parseSub2id("222_Cj0KCQ-AbC").orElseThrow().clickId());
        // case is preserved
        assertEquals("Cj0xY", SubidParser.parseSub2id("222_Cj0xY").orElseThrow().clickId());
    }

    @Test
    void degradesMissingOrInvalidGclidWithoutLosingAdgroup() {
        var noGclid = SubidParser.parseSub2id("222_").orElseThrow();
        assertEquals("222", noGclid.adGroupId());
        assertNull(noGclid.clickId());
        assertFalse(noGclid.hasGclid());
        var adgroupOnly = SubidParser.parseSub2id("222").orElseThrow();
        assertEquals("222", adgroupOnly.adGroupId());
        assertNull(adgroupOnly.clickId());
        var badChars = SubidParser.parseSub2id("222_Cj0 KCQ!").orElseThrow();
        assertEquals("222", badChars.adGroupId());
        assertNull(badChars.clickId());
        assertTrue(badChars.gclidRejected());
        var tooLong = SubidParser.parseSub2id("222_" + "a".repeat(129)).orElseThrow();
        assertEquals("222", tooLong.adGroupId());
        assertNull(tooLong.clickId());
        assertTrue(tooLong.gclidRejected());
    }

    @Test
    void sub2idWithoutUsableAdgroupIdIsEmpty() {
        for (String raw : new String[]{null, "", "   ", "abc_Cj0", "_Cj0", "222x_Cj0", " ", "x"}) {
            assertTrue(SubidParser.parseSub2id(raw).isEmpty(), "should be empty: " + raw);
        }
        assertTrue(SubidParser.parseSub2id("2".repeat(65) + "_Cj0").isEmpty());
        assertTrue(SubidParser.parseSub2id("222_" + "a".repeat(1021)).isEmpty());
    }
}
