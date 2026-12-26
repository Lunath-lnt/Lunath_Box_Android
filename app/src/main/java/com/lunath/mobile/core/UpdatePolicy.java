package com.lunath.mobile.core;

/**
 * Pure Java Android update decision policy.
 * Backend public feed semantics (verified against backend-test.cjs and patch-backend.mjs):
 * - Public endpoint /config/android-releases.json returns { version, update_time, releases: [...] }.
 * - Server computeAndroidPublicFeed only includes status active items (mapped to status:"active"),
 *   excludes paused and rolled_back originals, and maps rollback targets to the target package fields
 *   with isRollback:true, rollbackTarget:<rolled-back version string>, rollbackFromVersionCode:<bad versionCode>, rollout:100.
 * - When no device_id query is supplied, server leaves rollout in each item for client-side bucketing.
 *   Client fetches without device_id and applies RolloutPolicy once (no double filtering).
 */
public final class UpdatePolicy {
    public static final class Decision {
        public final boolean prompt;
        public final boolean forceUpdate;
        public final boolean rollback;
        public final boolean cancelableDialog;
        public final String reason;

        Decision(boolean prompt, boolean forceUpdate, boolean rollback, boolean cancelableDialog, String reason) {
            this.prompt = prompt;
            this.forceUpdate = forceUpdate;
            this.rollback = rollback;
            this.cancelableDialog = cancelableDialog;
            this.reason = reason;
        }

        static Decision none(String reason) {
            return new Decision(false, false, false, true, reason);
        }

        static Decision show(boolean force, boolean rollback) {
            return new Decision(true, force, rollback, !force, rollback ? "rollback_available" : "update_available");
        }
    }

    private UpdatePolicy() {
    }

    public static Decision evaluate(long currentVersionCode, String currentVersionName, UpdateChecker.Release r, String deviceId) {
        if (r == null) {
            return Decision.none("null_release");
        }
        String status = r.status == null ? "" : r.status.trim();
        if (!"active".equalsIgnoreCase(status)) {
            return Decision.none("status_not_active");
        }
        if (!UpdateChecker.isApkUrl(r.apkUrl)) {
            return Decision.none("invalid_apk_url");
        }
        if (r.sha256 == null || !r.sha256.matches("(?i)[0-9a-f]{64}")) {
            return Decision.none("invalid_sha256");
        }
        if (r.size <= 0L) {
            return Decision.none("invalid_size");
        }
        if (!RolloutPolicy.isInRollout(deviceId, r.versionCode, r.channel, r.rollout)) {
            return Decision.none("outside_rollout");
        }

        if (r.isRollback) {
            boolean affectedByRollback = (r.rollbackFromVersionCode > 0L && currentVersionCode == r.rollbackFromVersionCode)
                    || (r.versionCode > 0L && currentVersionCode > r.versionCode);
            if (affectedByRollback) {
                // Explicit downgrade prompt: target versionCode is lower than current device versionCode.
                return Decision.show(r.forceUpdate, true);
            }
            if (r.versionCode > 0L && r.versionCode > currentVersionCode) {
                return Decision.show(r.forceUpdate, false);
            }
            return Decision.none("already_on_target");
        }

        boolean newer;
        if (r.versionCode > 0L && currentVersionCode > 0L) {
            newer = r.versionCode > currentVersionCode;
        } else {
            newer = UpdateChecker.compareVersions(r.version, currentVersionName) > 0;
        }
        if (!newer) {
            return Decision.none("not_newer");
        }
        return Decision.show(r.forceUpdate, false);
    }
}
