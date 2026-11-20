package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/**
 * The order of the two saves whenever a stack moves between a player and the town's museum record (a placing, a
 * take-back, owed stacks handed over at the Door). The player's file is written by the engine on a ten second timer and
 * the town record after a three second debounce, so a hard stop between them puts a stack in both places or in neither.
 * The rule every caller follows: change the inventory, call {@link #playerNow}, change the record, call
 * {@link #townNow}. Then only a hard stop in the tick between the two writes can still go wrong, instead of any moment
 * in ten seconds, and a taken stack can never come back as a free copy.
 *
 * <p>Owner of the bodies: the fixer m2-fix-give. Callers in other files use these two signatures and nothing else.
 */
public final class MuseumSaves {
    private MuseumSaves() {}

    /**
     * Writes this player's file now. Call it on the thread of the world the player stands in, right after stacks left
     * or entered their inventory and before the town record that mirrors the change is asked to save.
     *
     * @return false when the player could not be saved now (gone, or the engine refused); the caller goes on either way
     */
    public static boolean playerNow(@Nonnull Ref<EntityStore> player) {
        return false; // stub: the engine's own timer saves the player, as before
    }

    /**
     * Marks the town changed and asks for its record to be written at the next tick of its home world, not after the
     * usual debounce. Call it on the home world's thread.
     */
    public static void townNow(@Nonnull TownManager towns, @Nonnull TownRecord town) {
        towns.updateTown(town); // stub: the debounced save, as before
    }
}
