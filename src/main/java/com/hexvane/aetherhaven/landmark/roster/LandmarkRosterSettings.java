package com.hexvane.aetherhaven.landmark.roster;

import com.hexvane.aetherhaven.landmark.LandmarkType;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The server settings of landmark clearing (design 7.3), read through this class and nowhere else.
 *
 * <p>The mod's config file ({@code AetherhavenPluginConfig}) and the settings page belong to the coordinator, so this
 * follows the {@code MuseumSettings} pattern: the keys and defaults live here, and wiring them to the config is one
 * call to {@link #setSource} (no caller changes). An admin may also set a runtime override with
 * {@code /ah landmarkroster policy}; it lasts until the server restarts.
 *
 * <p>A landmark type's {@code respawn} field, when it names a policy, wins over the server setting for that type.
 */
public final class LandmarkRosterSettings {
    /** {@code LandmarkRespawnPolicy}: {@code Never} (default), {@code AfterGameDays} or {@code Always}. */
    public static final String RESPAWN_POLICY = "LandmarkRespawnPolicy";
    /** {@code LandmarkRespawnDays}: game days before an {@code AfterGameDays} landmark refills. Default 30. */
    public static final String RESPAWN_DAYS = "LandmarkRespawnDays";

    public static final LandmarkRespawnPolicy DEFAULT_POLICY = LandmarkRespawnPolicy.NEVER;
    public static final int DEFAULT_DAYS = 30;
    /** The day counts the settings page should offer; 30 is the default. */
    public static final int[] OFFERED_DAYS = {1, 3, 7, 14, 30, 60};
    static final int MIN_DAYS = 1;
    static final int MAX_DAYS = 3650;

    /** Where the server values come from. */
    public interface Source {
        /** The configured policy name, or null for the default. */
        @Nullable
        String respawnPolicy();

        /** The configured day count, or a value below 1 for the default. */
        int respawnDays();
    }

    private static final Source DEFAULTS = new Source() {
        @Override
        public String respawnPolicy() {
            return null;
        }

        @Override
        public int respawnDays() {
            return DEFAULT_DAYS;
        }
    };

    private static volatile Source source = DEFAULTS;
    @Nullable
    private static volatile LandmarkRespawnPolicy overridePolicy;
    private static volatile int overrideDays;

    private LandmarkRosterSettings() {}

    /** The coordinator's hook: read the two values from the server config. Null restores the defaults. */
    public static void setSource(@Nullable Source newSource) {
        source = newSource == null ? DEFAULTS : newSource;
    }

    /** The server-wide policy: the admin override, else the config, else {@code Never}. */
    @Nonnull
    public static LandmarkRespawnPolicy serverPolicy() {
        LandmarkRespawnPolicy o = overridePolicy;
        if (o != null) {
            return o;
        }
        LandmarkRespawnPolicy p = LandmarkRespawnPolicy.parse(source.respawnPolicy());
        return p != null ? p : DEFAULT_POLICY;
    }

    /** Game days before an {@code AfterGameDays} landmark refills, clamped to 1 to 3650. */
    public static int respawnDays() {
        int days = overrideDays > 0 ? overrideDays : source.respawnDays();
        if (days < MIN_DAYS) {
            days = DEFAULT_DAYS;
        }
        return Math.min(days, MAX_DAYS);
    }

    /** The policy for one type: its own {@code respawn} when that names a policy, else the server's. */
    @Nonnull
    public static LandmarkRespawnPolicy policyFor(@Nullable LandmarkType type) {
        LandmarkRespawnPolicy own = type == null ? null : LandmarkRespawnPolicy.parse(type.respawn());
        return own != null ? own : serverPolicy();
    }

    /** Admin runtime override (not saved). Null policy and 0 days clear it. */
    public static void setOverride(@Nullable LandmarkRespawnPolicy policy, int days) {
        overridePolicy = policy;
        overrideDays = Math.max(0, Math.min(days, MAX_DAYS));
    }

    public static boolean hasOverride() {
        return overridePolicy != null || overrideDays > 0;
    }
}
