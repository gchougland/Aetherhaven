package com.hexvane.aetherhaven.archaeology;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitLifecycle;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSite;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSiteStore;
import com.hexvane.aetherhaven.archaeology.excavation.world.HytalePitWorld;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;

/**
 * {@code /ah test digmound}: a mound on the player's town land that the town has no record of (as older versions left
 * when they dropped the record of a mound whose section was not loaded) opens a dig like any other, instead of being
 * thrown away as "nothing here". Run it standing in a town you belong to, with a trowel or Field Brush in your pack. It
 * fills the pit in again afterwards.
 */
public final class DigMoundCheckCommand extends AbstractPlayerCommand {
    public DigMoundCheckCommand() {
        super("digmound", "Check that a mound the town lost track of still opens a dig");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(
        @Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world
    ) {
        playerRef.sendMessage(Message.raw("Dig mound check: " + run(world, ref, playerRef)));
    }

    @Nonnull
    private static String run(@Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        PitSiteStore pits = ExcavationService.store(world);
        if (plugin == null || pits == null) {
            return "FAIL at setup: the plugin or the pit file is not available";
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = null;
        for (TownRecord t : tm.allTowns()) {
            if (world.getName().equals(t.getWorldName()) && t.hasMemberOrOwner(playerRef.getUuid())) {
                town = t;
            }
        }
        if (town == null) {
            return "FAIL at setup: you belong to no town in this world";
        }
        int[] place = DigSpotService.findPlace(world, town, town.getArchaeology(), ThreadLocalRandom.current());
        if (place == null) {
            return "FAIL at setup: no free natural ground for a mound in the loaded part of " + town.getDisplayName();
        }
        int x = place[0], y = place[1], z = place[2];
        if (!ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, DigSpotService.DIG_SPOT_BLOCK, 0)) {
            return "FAIL at setup: the mound could not be placed at " + x + "," + y + "," + z;
        }
        // No record: the town has lost track of this mound.
        if (town.getArchaeology().findSpot(x, y, z) != null) {
            return "FAIL at setup: the town already has a record at " + x + "," + y + "," + z;
        }
        DigSpotService.dig(world, ref, x, y, z);
        PitSite site = pits.siteAt(x, y - 1, z);
        if (site == null) {
            boolean standing = DigSpotService.isDigSpot(world, x, y, z);
            if (standing) {
                ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, 0);
            }
            return "FAIL at dig: no pit opened at " + x + "," + y + "," + z + (standing
                ? " (the mound is still there: is a trowel or Field Brush in your pack?)" : " and the mound is gone");
        }
        boolean recordGone = town.getArchaeology().findSpot(x, y, z) == null;
        PitLifecycle.Restore restore = PitLifecycle.restore(new HytalePitWorld(world), site);
        try {
            if (restore == PitLifecycle.Restore.DONE) {
                pits.remove(site);
            }
        } catch (IOException e) {
            return "FAIL at cleanup: the pit was filled in but its record could not be removed: " + e;
        }
        if (!recordGone) {
            return "FAIL at dig: the pit opened but the mound's record was kept";
        }
        if (DigSpotService.isDigSpot(world, x, y, z)) {
            return "FAIL at cleanup: filling the pit in brought the mound back";
        }
        return "PASS. A mound with no record at " + x + "," + y + "," + z + " in " + town.getDisplayName()
            + " opened a dig, and the pit was filled in again (" + restore + ").";
    }
}
