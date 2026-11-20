package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumShows;
import javax.annotation.Nonnull;

/**
 * The {@code specimen} way of DESIGN 3.1: a static prop with a real ModelAsset and PersistentModel (proof P5 for creature models).
 * OWNER: m2-habitats. Empty until that role fills it; the registry entry in {@link MuseumShows} already points here.
 */
public final class ShowSpecimen implements MuseumShow {
    @Nonnull
    @Override
    public String word() {
        return MuseumShows.SPECIMEN;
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
