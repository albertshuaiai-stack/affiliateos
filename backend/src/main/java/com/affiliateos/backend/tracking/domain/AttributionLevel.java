package com.affiliateos.backend.tracking.domain;

/**
 * Attribution granularity from the external ids actually present (AD > CLICK >
 * ADGROUP > CAMPAIGN > NONE). "CLICK" is the channel-agnostic replacement for
 * the historical GCLID value.
 */
public enum AttributionLevel {
    AD,
    CLICK,
    ADGROUP,
    CAMPAIGN,
    NONE
}
