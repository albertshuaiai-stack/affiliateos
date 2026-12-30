package com.affiliateos.backend.tracking.application;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * R3-01 subid / sub2id parsing (4.6 §15.12.1):
 * - subid = "<campaignid>_<customerId>", both pure digits, split at the trailing
 *   underscore (equivalent to the only underscore); no truncation, no guessing.
 * - sub2id = "<adgroupid>_<gclid>", split at the FIRST underscore; the gclid may
 *   contain underscores and keeps its case. Missing/invalid gclid degrades to
 *   ADGROUP/CAMPAIGN (never an error), invalid adgroupid also degrades.
 */
public final class SubidParser {

    static final int MAX_SUBID_LENGTH = 256;
    static final int MAX_SUB2ID_LENGTH = 1024;
    static final Pattern SUBID = Pattern.compile("^(\\d{1,64})_(\\d{4,33})$");
    static final Pattern DIGITS_1_64 = Pattern.compile("^\\d{1,64}$");
    static final Pattern GCLID = Pattern.compile("^[A-Za-z0-9_-]{1,128}$");

    public record Subid(String campaignId, String customerId) {
    }

    /**
     * gclidRejected=true means a gclid part was present but invalid (too long or
     * bad characters); clickId is null in that case.
     */
    public record Sub2id(String adGroupId, String clickId, boolean gclidRejected) {
        public boolean hasGclid() {
            return clickId != null && !clickId.isEmpty();
        }
    }

    private SubidParser() {
    }

    public static Optional<Subid> parseSubid(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_SUBID_LENGTH) {
            return Optional.empty();
        }
        var matcher = SUBID.matcher(trimmed);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new Subid(matcher.group(1), matcher.group(2)));
    }

    /**
     * Returns empty when no usable adgroup id is present (sub2id blank or the id
     * part is not numeric); gclid problems are reported on the returned value.
     */
    public static Optional<Sub2id> parseSub2id(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_SUB2ID_LENGTH) {
            return Optional.empty();
        }
        int separator = trimmed.indexOf('_');
        String adGroupPart;
        String gclidPart;
        if (separator < 0) {
            adGroupPart = trimmed;
            gclidPart = null;
        } else {
            adGroupPart = trimmed.substring(0, separator);
            gclidPart = trimmed.substring(separator + 1);
        }
        if (!DIGITS_1_64.matcher(adGroupPart).matches()) {
            return Optional.empty();
        }
        if (gclidPart == null || gclidPart.isEmpty()) {
            return Optional.of(new Sub2id(adGroupPart, null, false));
        }
        if (!GCLID.matcher(gclidPart).matches()) {
            return Optional.of(new Sub2id(adGroupPart, null, true));
        }
        return Optional.of(new Sub2id(adGroupPart, gclidPart, false));
    }
}
