package com.lunath.mobile.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Rollout bucketing aligned byte-for-byte with backend computeAndroidPublicFeed.
 * Single-responsibility contract:
 * - The client requests /config/android-releases.json WITHOUT device_id query so the server does NOT pre-filter rollout.
 * - Server still filters status (paused excluded, rollback mapped) and sets rollout=100 on mapped rollback items.
 * - Client applies rollout filtering exactly once here using sha256(did + ":android:" + versionCode + ":" + channel) first 8 hex mod 100.
 */
public final class RolloutPolicy {
    private RolloutPolicy() {
    }

    public static int bucket(String deviceId, long versionCode, String channel) {
        String did = deviceId == null ? "" : deviceId.trim();
        String ch = channel == null || channel.trim().isEmpty() ? "stable" : channel.trim();
        String input = did + ":android:" + versionCode + ":" + ch;
        String hex = sha256Hex(input);
        long first8 = Long.parseLong(hex.substring(0, 8), 16);
        return (int) (first8 % 100L);
    }

    public static boolean isInRollout(String deviceId, long versionCode, String channel, int rolloutPercent) {
        int pct = Math.max(0, Math.min(100, rolloutPercent));
        if (pct <= 0) {
            return false;
        }
        if (pct >= 100) {
            return true;
        }
        if (deviceId == null || deviceId.trim().isEmpty()) {
            return false;
        }
        return bucket(deviceId.trim(), versionCode, channel) < pct;
    }

    public static String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) {
                sb.append(String.format(Locale.US, "%02x", b & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
