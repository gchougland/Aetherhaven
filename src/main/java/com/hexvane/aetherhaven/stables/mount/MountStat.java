package com.hexvane.aetherhaven.stables.mount;

import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The stats a mount can be trained in. */
public enum MountStat {
    SPEED("Speed"),
    JUMP("Jump"),
    HEALTH("Health");

    private final String jsonKey;

    MountStat(String jsonKey) {
        this.jsonKey = jsonKey;
    }

    @Nonnull
    public String jsonKey() {
        return jsonKey;
    }

    /** The lowercase id used in saves, dialogue actions and commands. */
    @Nonnull
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    @Nullable
    public static MountStat parse(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        for (MountStat stat : values()) {
            if (stat.id().equalsIgnoreCase(raw.trim()) || stat.jsonKey.equalsIgnoreCase(raw.trim())) {
                return stat;
            }
        }
        return null;
    }
}
