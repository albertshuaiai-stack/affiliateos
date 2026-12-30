package com.affiliateos.backend.tracking.application;

import java.util.Map;
import java.util.Set;

/** Platform parameter adapter (Phase A: BonusArrive only; Google-shaped subid/sub2id). */
public interface PostbackAdapter {

    /** Upper-case network codes handled by this adapter. */
    Set<String> networkCodes();

    /** Advertising traffic source recorded on attribution (GOOGLE_ADS in Phase A). */
    String trafficSource();

    String adapterCode();

    String paramsSchemaVersion();

    /**
     * Parses the raw postback parameters. Unknown conversion status returns
     * status=null (caller records IGNORED); invalid required fields / numbers
     * throw TrackingValidationException.
     */
    ParsedPostback parse(Map<String, String> params);
}
