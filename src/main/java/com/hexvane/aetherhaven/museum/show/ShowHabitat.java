package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumShows;
import javax.annotation.Nonnull;

/**
 * The {@code habitat} way of DESIGN 3.1: one caged NPC per exhibit in a shared volume (swim, walk, leash); also writes the habitat's water.
 * OWNER: m2-habitats. Empty until that role fills it; the registry entry in {@link MuseumShows} already points here.
 */
public final class ShowHabitat implements MuseumShow {
    @Nonnull
    @Override
    public String word() {
        return MuseumShows.HABITAT;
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
     * DESIGN 4.2 step 6, part 1: writes (or clears) the water of every swim habitat from its boxes, by its
     * {@code fillAt}. World thread, synchronous, idempotent. Called by the dispatcher BEFORE any reconcile. Returns
     * the number of fluid cells changed.
     */
    public int water(@Nonnull Context context) {
        return 0;
    }

    /**
     * Sets the leash point of every leashed resident from Java. Called by the dispatcher on every wake, after
     * {@link #reconcile}. Returns how many residents were given their point.
     */
    public int leash(@Nonnull Context context) {
        return 0;
    }

    /**
     * The habitat refusals of DESIGN 4.1, owned by m2-habitats and called by m2-plan's plan-time readback (DESIGN 4.2
     * step 2) for every habitat of a room: {@code walk} is refused unless every edge cell of the box has a solid wall
     * {@code MuseumHabitat.WALK_WALL_HEIGHT} high; {@code leash} is refused if a home point is closer than
     * {@code MuseumHabitat.LEASH_MARGIN} to the box edge. {@code solidAt} answers for a cell {x, y, z} in the same
     * coordinates as {@code habitat.boxes()}, read from the PREFAB (not the world). Pure, any thread.
     *
     * @return null when the habitat is accepted, else the reason, written after "room &lt;id&gt; refused: "; B0 accepts all
     */
    @javax.annotation.Nullable
    public static String refusal(@Nonnull com.hexvane.aetherhaven.museum.MuseumHabitat habitat, @Nonnull java.util.function.Predicate<int[]> solidAt) {
        return null;
    }

    /**
     * Called once from MuseumBootstrap.register during plugin setup. m2-habitats: register any system, component or
     * codec this role's shows need here. Empty in B0.
     */
    public static void register(@Nonnull com.hexvane.aetherhaven.AetherhavenPlugin core, @Nonnull com.hypixel.hytale.server.core.plugin.JavaPlugin host) {}
}
