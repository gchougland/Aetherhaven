package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumShows;
import javax.annotation.Nonnull;

/**
 * The {@code creature} way of DESIGN 3.1: one caged NPC in its own Vivarium Tank (takes over MuseumExhibitCritters).
 * OWNER: m2-habitats. Empty until that role fills it; the registry entry in {@link MuseumShows} already points here.
 */
public final class ShowCreature implements MuseumShow {
    @Nonnull
    @Override
    public String word() {
        return MuseumShows.CREATURE;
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
