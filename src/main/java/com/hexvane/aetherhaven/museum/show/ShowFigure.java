package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumShows;
import javax.annotation.Nonnull;

/**
 * The {@code figure} way of DESIGN 3.1: one prop entity on the player skeleton wearing the recorded armour; removed and spawned again on every wake and on any armour difference.
 * OWNER: m2-figures. Empty until that role fills it; the registry entry in {@link MuseumShows} already points here.
 */
public final class ShowFigure implements MuseumShow {
    @Nonnull
    @Override
    public String word() {
        return MuseumShows.FIGURE;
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

    /**
     * Called once from MuseumBootstrap.register during plugin setup. m2-figures: register any system, component or
     * codec this role's shows need here. Empty in B0.
     */
    public static void register(@Nonnull com.hexvane.aetherhaven.AetherhavenPlugin core, @Nonnull com.hypixel.hytale.server.core.plugin.JavaPlugin host) {}
}
