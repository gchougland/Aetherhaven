package com.hexvane.aetherhaven.landmark;

import java.util.Locale;
import javax.annotation.Nullable;

/** Where a landmark stands for its world. Discovery is per player and lives elsewhere ({@link LandmarkDiscovery}). */
public enum LandmarkState {
    WILD,
    CLEARED,
    CLAIMED,
    ABANDONED;

    /** The state named by {@code raw} (any case), or null. */
    @Nullable
    public static LandmarkState parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
