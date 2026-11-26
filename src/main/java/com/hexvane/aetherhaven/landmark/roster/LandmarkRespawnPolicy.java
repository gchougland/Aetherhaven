package com.hexvane.aetherhaven.landmark.roster;

import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What happens to a landmark's guardians once it is cleared (design 7.3). The server setting
 * {@link LandmarkRosterSettings#RESPAWN_POLICY} picks one; a landmark type may override it with its {@code respawn}.
 */
public enum LandmarkRespawnPolicy {
    /** The default. The landmark's spawn markers are removed and it stays cleared for good. */
    NEVER("Never"),
    /**
     * The markers are removed as for {@link #NEVER}, their data kept on the roster. After the set number of game days
     * with no player inside, the markers are put back and the landmark returns to wild.
     */
    AFTER_GAME_DAYS("AfterGameDays"),
    /** The markers are left alone and refill on their own timers; the first new guardian makes the landmark wild. */
    ALWAYS("Always");

    private final String configName;

    LandmarkRespawnPolicy(@Nonnull String configName) {
        this.configName = configName;
    }

    /** The name used in config files and commands: {@code Never}, {@code AfterGameDays}, {@code Always}. */
    @Nonnull
    public String configName() {
        return configName;
    }

    /** Parses a config name (any case, with or without underscores); null for blank or unknown text. */
    @Nullable
    public static LandmarkRespawnPolicy parse(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String want = raw.trim().replace("_", "").toLowerCase(Locale.ROOT);
        if (want.isEmpty()) {
            return null;
        }
        for (LandmarkRespawnPolicy p : values()) {
            if (p.configName.toLowerCase(Locale.ROOT).equals(want)) {
                return p;
            }
        }
        return null;
    }
}
