package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumShows;
import javax.annotation.Nonnull;

/**
 * The {@code block} way of DESIGN 3.1: the real block set in a cell by code (an ore, a flower, a painting).
 * OWNER: m2-mounts. Empty until that role fills it; the registry entry in {@link MuseumShows} already points here.
 */
public final class ShowBlock implements MuseumShow {
    @Nonnull
    @Override
    public String word() {
        return MuseumShows.BLOCK;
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
