package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumDisplayService;
import com.hexvane.aetherhaven.museum.MuseumShows;
import javax.annotation.Nonnull;

/**
 * The {@code posed} way of DESIGN 3.1: the display entity (the item, so it is saved) carrying a model built from the
 * item's own model file, at the attitude its mount's kind gives it. OWNER: m2-mounts.
 *
 * <p>Yaw is the seat's (mount facing, room turn, the slot's own turn) plus the kind's pose for the item's family;
 * pitch and roll come from the kind's pose and are 0 in every core file until a person has seen the client tilt a
 * model (proof P3). The size is the slot's, the exhibit's or the kind's, times the item's own {@code Scale}.
 *
 * <p>After a reload the engine brings back the item and its place, not the code-built model. Proof P9 (a model put
 * back on the same entity reaches a viewer) was not run, so the fallback the design names is what is built: a display
 * found without its model is removed and stood up again, which is the first-spawn packet that is proved.
 *
 * <p>An item with no model file of its own (a relic or a trophy is a block item) is not shown here: it stands as
 * its real block ({@code ShowBlock}) or as its item ({@code ShowItem}). Strays are swept by the item way.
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
        return MuseumDisplayService.reconcileSeats(context, MuseumShows.POSED);
    }

    @Override
    public int sweep(@Nonnull Context context) {
        return 0;
    }

    @Override
    public int count(@Nonnull Context context) {
        return MuseumDisplayService.countSeats(context, MuseumShows.POSED);
    }
}
