package com.hexvane.aetherhaven.landmark.hosts;

import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.archaeology.DigSpotService;
import com.hexvane.aetherhaven.archaeology.TownArchaeology;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationIds;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A landmark's dig mound when a player uses it. Called from {@code DigSpotService.dig} before it decides the mound
 * is nobody's: a landmark's mound is kept, and dug only once the landmark is claimed and its land is the town's
 * (design 16, open question 12). Then it becomes one of that town's dig spots, so the excavation is the town's own,
 * with no new rules for pits outside towns.
 */
public final class LandmarkDigMounds {
    private static final String LANG = "aetherhaven_landmarkhosts.";

    private LandmarkDigMounds() {}

    /** The landmark whose saved, undug mound is this cell, or null. World thread. */
    @Nullable
    static LandmarkRecord ownerOf(@Nonnull World world, int x, int y, int z) {
        if (!LandmarksFeature.enabled()) {
            return null;
        }
        for (LandmarkRecord r : LandmarkRegistry.all(world)) {
            int[] c = LandmarkHosts.moundCell(r);
            if (c != null && c[0] == x && c[1] == y && c[2] == z && !LandmarkHosts.moundDug(r)) {
                return r;
            }
        }
        return null;
    }

    /**
     * Handles a use of a landmark's mound.
     *
     * @param town the town whose land the cell is in, or null
     * @return true when the use was dealt with here and {@code dig} must stop; false when it is not a landmark mound,
     *     or when the mound has just become one of {@code town}'s dig spots and {@code dig} carries on as for any other
     */
    public static boolean handle(
        @Nonnull World world, @Nonnull Ref<EntityStore> playerRef, @Nonnull PlayerRef identity, @Nullable TownRecord town,
        @Nonnull TownManager tm, int x, int y, int z
    ) {
        LandmarkRecord r = ownerOf(world, x, y, z);
        if (r == null) {
            return false;
        }
        boolean ours = town != null && r.state() == LandmarkState.CLAIMED && town.getTownId().equals(r.claimedBy());
        if (!ours) {
            NotificationUtil.sendNotification(identity.getPacketHandler(), Message.translation(LANG + "mound.claimFirst"),
                NotificationStyle.Default);
            return true;
        }
        Store<EntityStore> store = playerRef.getStore();
        var inventory = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        if (inventory == null
            || (!com.hexvane.aetherhaven.backpack.ToolBags.has(inventory, DigSpotService.TROWEL_ITEM)
                && !com.hexvane.aetherhaven.backpack.ToolBags.has(inventory, ExcavationIds.BRUSH_ITEM))) {
            return false; // dig itself says a tool is needed; the mound stays the landmark's
        }
        TownArchaeology state = town.getArchaeology();
        if (state.findSpot(x, y, z) == null) {
            state.addSpot(new TownArchaeology.DigSpot(x, y, z, VillagerReputationService.currentGameEpochDay(store)));
            tm.updateTown(town);
        }
        JsonObject hosts = r.hosts();
        JsonObject m = LandmarkHosts.obj(hosts, LandmarkHosts.DIG_MOUND);
        if (m != null) {
            m.addProperty("dug", true);
            LandmarkRegistry.edit(world, r.id(), e -> e.hosts(hosts));
        }
        return false;
    }
}
