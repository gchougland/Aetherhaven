package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumShows;
import javax.annotation.Nonnull;

/**
 * The {@code posed} way of DESIGN 3.1: an item entity plus a model built from the item's own model file, yaw only (proof P9).
 * OWNER: m2-mounts. Empty until that role fills it; the registry entry in {@link MuseumShows} already points here.
 */
public final class ShowPosed implements MuseumShow {
    @Nonnull
    @Override
    public String word() {
        return MuseumShows.POSED;
    }

    @Nonnull
    @Override
    public Result reconcile(@Nonnull Context context) {
        return Result.NONE;
    }

    @Override
    public int sweep(@Nonnull Context context) {
        return 0;
    }

    @Override
    public int count(@Nonnull Context context) {
        return 0;
    }
}
