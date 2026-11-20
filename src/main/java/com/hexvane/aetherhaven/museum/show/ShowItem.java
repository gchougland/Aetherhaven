package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumDisplayService;
import com.hexvane.aetherhaven.museum.MuseumShows;
import javax.annotation.Nonnull;

/**
 * The {@code item} way of DESIGN 3.1: an item entity nobody can pick up, at the seat point. OWNER: m2-mounts.
 *
 * <p>The entity is saved by the engine and recognised again by its item and its place, so nothing is remembered.
 * This way also takes the seats another word falls back to on this server: a {@code posed} or {@code block} seat
 * whose item has neither a model file nor a block ({@code MuseumDisplayService.wayOf}).
 *
 * <p>The {@code item} and the {@code posed} way own the same kind of entity (the posed one carries a model as well),
 * so strays of both are swept here, once.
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
        return MuseumDisplayService.reconcileSeats(context, MuseumShows.ITEM);
    }

    @Override
    public int sweep(@Nonnull Context context) {
        return MuseumDisplayService.sweepDisplays(context);
    }

    @Override
    public int count(@Nonnull Context context) {
        return MuseumDisplayService.countSeats(context, MuseumShows.ITEM);
    }
}
