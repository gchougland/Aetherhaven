package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumShows;
import javax.annotation.Nonnull;

/**
 * The {@code item} way of DESIGN 3.1: an item entity at the seat point (the item is saved by the engine; reconcile counts it).
 * OWNER: m2-mounts. Empty until that role fills it; the registry entry in {@link MuseumShows} already points here.
 */
public final class ShowItem implements MuseumShow {
    @Nonnull
    @Override
    public String word() {
        return MuseumShows.ITEM;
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
