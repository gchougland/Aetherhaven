package com.hexvane.aetherhaven.posting;

import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Why an NPC is at its posted place. */
public enum PostingDuty {
    RESIDENT,
    REPAIR_CREW,
    EXPEDITION,
    HOMESTEADER;

    /** Reads a saved or typed duty; anything unknown is {@link #RESIDENT}, the default. */
    @Nonnull
    public static PostingDuty parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return RESIDENT;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return RESIDENT;
        }
    }
}
