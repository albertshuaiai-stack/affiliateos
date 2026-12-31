package com.affiliateos.backend.commission.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Commission hashing helpers: observation fingerprint and rule-snapshot hash (SHA-256 hex). */
public final class CommissionHashes {

    private CommissionHashes() {
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    /** 4.7 §6.1: sha256(conversionId|status|rawCommissionAmount|rawCommissionCurrency|sourceEventId). */
    public static String observationFingerprint(Object conversionId, Object status, Object rawCommissionAmount,
                                                Object rawCommissionCurrency, Object sourceEventId) {
        return sha256Hex(conversionId + "|" + status + "|" + rawCommissionAmount + "|"
                + rawCommissionCurrency + "|" + (sourceEventId == null ? "" : sourceEventId));
    }
}
