package com.hexvane.aetherhaven.command;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.museum.MuseumCatalog;
import com.hexvane.aetherhaven.museum.MuseumPolicy;
import com.hexvane.aetherhaven.museum.MuseumWing;
import com.hexvane.aetherhaven.museum.TownMuseum;
import com.hexvane.aetherhaven.placement.PlotFootprintUtil;
import com.hexvane.aetherhaven.placement.PlotPlacementValidator;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.nio.file.Path;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * {@code /ah test charterguard}: asks the real placement check about a standard house put over the player's town
 * charter at three heights, and prints what the old one-cell rule would have answered beside it.
 *
 * <p>{@code /ah test museumtooltip <place|takeback> <itemId>}: writes or removes one piece in the player's town Museum
 * record, as a placing or a take-back does, so the "would take this" tooltip line can be watched coming and going.
 */
final class CharterGuardCheck extends AbstractPlayerCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final String LINE = "Charter guard: ";

    CharterGuardCheck() {
        super("charterguard", "Ask the plot placement check about a house put over the town charter");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(
        @Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownRecord town = town(plugin, world, store, ref);
        if (plugin == null || town == null) {
            say(playerRef, "FAIL no town for this player in this world");
            return;
        }
        ConstructionDefinition def = plugin.getConstructionCatalog().get(AetherhavenConstants.CONSTRUCTION_PLOT_HOUSE);
        Path prefabPath = def == null ? null : PrefabResolveUtil.resolvePrefabPath(def.getPrefabPath());
        if (prefabPath == null) {
            say(playerRef, "FAIL no standard house prefab");
            return;
        }
        IPrefabBuffer buf = PrefabBufferUtil.getCached(prefabPath);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        int cx = town.getCharterX(), cy = town.getCharterY(), cz = town.getCharterZ();
        PlotFootprintRecord at0 = PlotFootprintUtil.computeFootprint(new Vector3i(0, 0, 0), Rotation.None, buf, def);
        int baseX = cx - (at0.getMinX() + at0.getMaxX()) / 2;
        int baseZ = cz - (at0.getMinZ() + at0.getMaxZ()) / 2;
        Vector3i charter = new Vector3i(cx, cy, cz);
        int refused = 0;
        for (int lift : new int[] {0, 2, 3}) {
            Vector3i origin = new Vector3i(baseX, cy + lift - at0.getMinY(), baseZ);
            PlotFootprintRecord fp = PlotFootprintUtil.computeFootprint(origin, Rotation.None, buf, def);
            boolean oldRule = fp.containsBlock(cx, cy, cz);
            String err = PlotPlacementValidator.validateWithResolvedHeights(
                world, tm, town, playerRef.getUuid(), charter, charter, origin, Rotation.None, def, plugin, null);
            boolean refusedNow = err != null && err.contains("charter");
            if (refusedNow) {
                refused++;
            }
            say(playerRef, String.format(
                "house floor %d above the charter (box y %d..%d): old one-cell rule %s; placement now says: %s",
                lift, fp.getMinY(), fp.getMaxY(), oldRule ? "refused" : "ALLOWED", err == null ? "allowed" : err));
        }
        say(playerRef, (refused == 3 ? "PASS" : "FAIL") + " " + refused + " of 3 placements over the charter refused");
    }

    @Nullable
    static TownRecord town(@Nullable AetherhavenPlugin plugin, World world, Store<EntityStore> store, Ref<EntityStore> ref) {
        if (plugin == null) {
            return null;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        return TownPlayerResolution.resolveActiveTown(world, store, ref, tm);
    }

    static void say(@Nonnull PlayerRef player, @Nonnull String text) {
        player.sendMessage(Message.raw(LINE + text));
        LOG.atInfo().log("%s%s", LINE, text);
    }

    /** {@code /ah test museumtooltip <place|takeback> <itemId>}. */
    static final class MuseumTooltip extends AbstractPlayerCommand {
        private final RequiredArg<String> action = withRequiredArg("action", "place or takeback", ArgTypes.STRING);
        private final RequiredArg<String> item = withRequiredArg("itemId", "an exhibit's item id", ArgTypes.STRING);

        MuseumTooltip() {
            super("museumtooltip", "Write or remove one piece in the town Museum record to watch the tooltip line");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            TownRecord town = town(plugin, world, store, ref);
            String itemId = context.get(item);
            MuseumWing wing = null;
            for (MuseumWing w : MuseumCatalog.current().wings()) {
                if (w.has(itemId)) {
                    wing = w;
                    break;
                }
            }
            if (town == null || wing == null || !world.getName().equals(town.getWorldName())) {
                playerRef.sendMessage(Message.raw("Museum tooltip: FAIL no town here or " + itemId + " is not an exhibit"));
                return;
            }
            TownMuseum museum = town.getMuseum();
            boolean place = "place".equalsIgnoreCase(context.get(action));
            boolean changed = place
                ? MuseumPolicy.record(museum, wing, itemId, playerRef.getUsername(), playerRef.getUuid().toString(), 0L)
                : museum.wing(wing.id()).donated().remove(itemId) != null;
            AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
            String text = "Museum tooltip: " + (place ? "placed " : "took back ") + itemId + " in wing " + wing.id() + (changed ? "" : " (no change)");
            playerRef.sendMessage(Message.raw(text));
            LOG.atInfo().log("%s", text);
        }
    }
}
