package com.hexvane.aetherhaven.lockpick.found;

import com.hexvane.aetherhaven.jewelry.LootChestBonusApplier;
import com.hexvane.aetherhaven.lockpick.StrongboxTier;
import com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Where found strongboxes come from. Each source is one call from the system that already runs the event (a raid's
 * last kill, a captive cut loose, a world chest filled, a hunt won) and its rates are in the sources data. With the
 * Lockpicking pack off nothing is added and every source keeps only its own loot.
 */
public final class FoundStrongboxSources {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    /** Where each raid's named boss fell, by quest board instance id, until the raid's last kill. */
    private static final Map<String, Vector3d> BOSS_FELL = new ConcurrentHashMap<>();

    private FoundStrongboxSources() {}

    @Nullable
    static StrongboxSources.Source source(@Nonnull String id) {
        return FoundStrongboxService.enabled() ? StrongboxSourcesCatalog.get().source(id) : null;
    }

    // ------------------------------------------------------------------ the raid's war chest

    /**
     * A raider of a board raid fell. Remembers where the raid's named boss fell; on the raid's last kill a war chest
     * (two for a named horde) stands where the boss fell, or else where this last raider did, reserved for a few minutes
     * for the players near it. Called from the death system: only reads here, the block is placed afterwards.
     */
    public static void raidMobFell(
        @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> victim, @Nonnull QuestBoardSlotRecord slot, boolean last
    ) {
        StrongboxSources.Source raid = source(StrongboxSources.RAID);
        if (raid == null || slot.isRescueQuest() || !slot.isRaidQuest()) {
            return;
        }
        String instance = slot.instanceIdOrEmpty();
        TransformComponent tc = store.getComponent(victim, TransformComponent.getComponentType());
        if (tc == null) {
            return;
        }
        Vector3d fell = new Vector3d(tc.getPosition());
        StrongboxSources.Entry entry = slot.getConfigEntryId() == null ? null : raid.entries().get(slot.getConfigEntryId());
        NPCComponent npc = store.getComponent(victim, NPCComponent.getComponentType());
        String role = npc == null || npc.getRoleName() == null ? "" : npc.getRoleName().trim();
        if (entry != null && entry.bossRole() != null && entry.bossRole().equals(role)) {
            BOSS_FELL.put(instance, fell);
        }
        if (!last) {
            return;
        }
        Vector3d at = BOSS_FELL.remove(instance);
        Vector3d where = at != null ? at : fell;
        List<String> tiers = FoundStrongboxRules.raidChests(raid, slot.getConfigEntryId(), slot.getQuestRank(),
            ThreadLocalRandom.current(), FoundStrongboxService::placeable);
        if (tiers.isEmpty()) {
            return;
        }
        World world = store.getExternalData().getWorld();
        long reserveMs = raid.reserveMinutes() * 60_000L;
        double radius = raid.reserveRadius() > 0 ? raid.reserveRadius() : 48;
        world.execute(() -> placeWarChests(world, where, tiers, radius, reserveMs));
    }

    static int placeWarChests(@Nonnull World world, @Nonnull Vector3d where, @Nonnull List<String> tiers, double radius, long reserveMs) {
        List<UUID> near = FoundStrongboxService.playersNear(world, where, radius);
        int placed = 0;
        int bx = (int) Math.floor(where.x);
        int by = (int) Math.floor(where.y);
        int bz = (int) Math.floor(where.z);
        for (int i = 0; i < tiers.size(); i++) {
            int[] spot = findSpot(world, bx + i, by, bz);
            if (spot == null) {
                continue;
            }
            FoundStrongbox box = FoundStrongboxService.place(world, spot[0], spot[1], spot[2], tiers.get(i), FoundStrongboxRules.LOOK_WAR,
                StrongboxSources.RAID, near, reserveMs, ThreadLocalRandom.current());
            if (box != null) {
                placed++;
                FoundStrongboxService.playAt(world, FoundStrongboxService.WAR_CHEST_SOUND, spot[0] + 0.5, spot[1] + 0.3, spot[2] + 0.5);
            }
        }
        if (placed > 0) {
            tell(world, near, "raid.chest");
            LOGGER.atInfo().log("Found strongboxes: %d war chest(s) at %d,%d,%d", placed, bx, by, bz);
        }
        return placed;
    }

    // ------------------------------------------------------------------ the rescue camp's pay chest

    /**
     * A captive was cut loose: the captors' pay chest may be found beside the camp, outside the camp's own ground so it
     * is still there after the camp is taken down. The player who freed them is told.
     */
    public static void rescueFreed(@Nonnull World world, @Nonnull QuestBoardSlotRecord slot, @Nullable UUID freedBy) {
        StrongboxSources.Source rescue = source(StrongboxSources.RESCUE);
        int[] spot = slot.getRescueCaptiveSpot();
        if (rescue == null || spot == null) {
            return;
        }
        String tier = FoundStrongboxRules.roll(rescue, slot.getQuestRank() == null ? "*" : slot.getQuestRank(),
            ThreadLocalRandom.current(), FoundStrongboxService::placeable);
        if (tier == null) {
            return;
        }
        int[] at = findSpot(world, spot[0], spot[1], spot[2] + 2);
        if (at == null) {
            at = findSpot(world, spot[0] + 1, spot[1], spot[2] - 2);
        }
        if (at == null) {
            return;
        }
        FoundStrongbox box = FoundStrongboxService.place(world, at[0], at[1], at[2], tier, FoundStrongboxRules.lookOf(rescue),
            StrongboxSources.RESCUE, List.of(), 0L, ThreadLocalRandom.current());
        if (box != null && freedBy != null) {
            tell(world, List.of(freedBy), "rescue.chest");
        }
    }

    // ------------------------------------------------------------------ world loot chests

    /**
     * A world loot chest is filled: sometimes a small locked strongbox lies among its loot, the item, since the chest
     * itself is the find. Zone 1 to 4 by the adventure zone of the chest.
     */
    public static boolean lootChestBox(@Nonnull SimpleItemContainer inv, @Nonnull ThreadLocalRandom rnd, int adventureZoneIndex) {
        StrongboxSources.Source chest = source(StrongboxSources.LOOT_CHEST);
        if (chest == null) {
            return false;
        }
        String tierId = FoundStrongboxRules.roll(chest, Integer.toString(Math.max(1, adventureZoneIndex)), rnd,
            FoundStrongboxService::itemExists);
        StrongboxTier tier = FoundStrongboxService.tier(tierId);
        if (tier == null) {
            return false;
        }
        short slot = LootChestBonusApplier.randomEmptySlot(inv, rnd);
        return slot >= 0 && inv.addItemStackToSlot(slot, new ItemStack(tier.itemId(), 1)).succeeded();
    }

    // ------------------------------------------------------------------ the Monster Hunter's bounty

    /** Kael pays a hard hunt's bounty with a box taken off the last one he skinned. Returns the spoils with it added. */
    @Nonnull
    public static Map<String, Integer> withHuntBounty(@Nonnull String familyId, @Nonnull Map<String, Integer> spoils) {
        StrongboxSources.Source hunt = source(StrongboxSources.HUNT);
        String tierId = hunt == null ? null : FoundStrongboxRules.roll(hunt, familyId, ThreadLocalRandom.current(),
            FoundStrongboxService::itemExists);
        StrongboxTier tier = FoundStrongboxService.tier(tierId);
        if (tier == null) {
            return spoils;
        }
        Map<String, Integer> out = new LinkedHashMap<>(spoils);
        out.merge(tier.itemId(), 1, Integer::sum);
        return Map.copyOf(out);
    }

    // ------------------------------------------------------------------ shared

    /**
     * A cell a box can stand in near the given one: empty, with something solid under it and no box beside it. Looks
     * a little up and down and to the sides. Only chunks in memory. Public for the landmark hosts.
     */
    @Nullable
    public static int[] findSpot(@Nonnull World world, int x, int y, int z) {
        int[][] around = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}, {2, 0}, {0, 2}, {-2, 0}, {0, -2}};
        for (int[] d : around) {
            int cx = x + d[0];
            int cz = z + d[1];
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, cx, cz)) {
                continue;
            }
            for (int dy : new int[] {0, 1, -1, 2, -2, 3}) {
                int cy = y + dy;
                if (cy < 1 || cy > 318) {
                    continue;
                }
                if (!clearCell(world, cx, cy, cz) || !clearCell(world, cx, cy + 1, cz)) {
                    continue;
                }
                // Solid ground under it: a box never stands on a plant, a slab of air or another box.
                BlockType below = ChunkSectionBlockUtil.blockType(world, cx, cy - 1, cz);
                if (below == null || ChunkSectionBlockUtil.blockId(world, cx, cy - 1, cz) == BlockType.EMPTY_ID
                    || below.getMaterial() != BlockMaterial.Solid || FoundStrongboxService.isFoundBlock(below)) {
                    continue;
                }
                return new int[] {cx, cy, cz};
            }
        }
        return null;
    }

    /** Air, or something soft the box may push aside (grass, a flower): anything that is not a solid block or a box. */
    static boolean clearCell(@Nonnull World world, int x, int y, int z) {
        if (ChunkSectionBlockUtil.blockId(world, x, y, z) == BlockType.EMPTY_ID) {
            return true;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type != null && type.getMaterial() != BlockMaterial.Solid && !FoundStrongboxService.isFoundBlock(type)
            && !FoundStrongboxDawn.hasFluid(world, x, y, z) && ChunkSectionBlockUtil.blockEntityRefAt(world, x, y, z) == null;
    }

    static void tell(@Nonnull World world, @Nonnull List<UUID> players, @Nonnull String key) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (UUID player : players) {
            Ref<EntityStore> ref = store.getExternalData().getRefFromUUID(player);
            PlayerRef identity = ref == null || !ref.isValid() ? null : store.getComponent(ref, PlayerRef.getComponentType());
            if (identity != null) {
                NotificationUtil.sendNotification(identity.getPacketHandler(), Message.translation(FoundStrongboxService.LANG + key),
                    NotificationStyle.Success);
            }
        }
    }

    /** For the checks: a fresh random each roll. */
    @Nonnull
    static Random random() {
        return ThreadLocalRandom.current();
    }
}
