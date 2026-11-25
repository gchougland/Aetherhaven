package com.hexvane.aetherhaven.lockpick.found;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.lockpick.LockPuzzle;
import com.hexvane.aetherhaven.lockpick.LockpickCatalog;
import com.hexvane.aetherhaven.lockpick.LockpickService;
import com.hexvane.aetherhaven.lockpick.StrongboxTier;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.territory.TownTerritoryGuard;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * Found strongboxes in the world: placing them, who may work one, its lock across restarts, opening it where it
 * stands, and crumbling it at the next dawn. Call on the world thread, outside tick systems; never loads a chunk
 * except where a method says so.
 */
public final class FoundStrongboxService {
    public static final String BLOCK_PREFIX = "Aetherhaven_Found_Strongbox_";
    public static final String LANG = "aetherhaven_found_strongbox.";
    static final String FILE_NAME = "found_strongboxes.json";
    /** The box's own sounds: the lid as it lifts, crumbling at dawn, pried loose, a war chest landing, a box washed up. */
    static final String LID_SOUND = "Aetherhaven_Found_Strongbox_Lid";
    static final String CRUMBLE_SOUND = "Aetherhaven_Found_Strongbox_Crumble";
    static final String PRY_SOUND = "Aetherhaven_Found_Strongbox_Pry";
    static final String WAR_CHEST_SOUND = "Aetherhaven_Found_War_Chest_Land";
    static final String WASH_UP_SOUND = "Aetherhaven_Found_Strongbox_Wash_Up";
    static final String CRUMBLE_DUST = "Block_Break_Dust";
    /** A picker who drops out without closing the page frees the box after this long. */
    static final long PICKER_MS = 10L * 60_000L;
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Map<String, FoundStrongboxStore> STORES = new ConcurrentHashMap<>();
    private static final Map<String, Picker> PICKERS = new ConcurrentHashMap<>();

    private record Picker(@Nonnull UUID player, long untilMs) {}

    private FoundStrongboxService() {}

    public static boolean enabled() {
        return AetherhavenFeatures.isLoaded(AetherhavenPluginIds.LOCKPICKING);
    }

    // ------------------------------------------------------------------ store

    /** The boxes of this world, read from disk the first time; null when the file cannot be read. */
    @Nullable
    public static FoundStrongboxStore store(@Nonnull World world) {
        FoundStrongboxStore known = STORES.get(world.getName());
        if (known != null) {
            return known;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return null;
        }
        Path file = TownManager.pluginData(plugin).resolve("worlds").resolve(safeName(world.getName())).resolve(FILE_NAME);
        try {
            FoundStrongboxStore opened = FoundStrongboxStore.open(file);
            STORES.put(world.getName(), opened);
            return opened;
        } catch (IOException e) {
            LOGGER.atSevere().withCause(e).log("Found strongboxes: cannot read %s; no box is placed in %s until it is fixed", file, world.getName());
            return null;
        }
    }

    /** Forgets what is in memory, so the next call reads the file again. For the restart check and a reload. */
    public static void forgetMemory() {
        STORES.clear();
        PICKERS.clear();
    }

    @Nonnull
    static String safeName(@Nonnull String worldName) {
        StringBuilder sb = new StringBuilder();
        for (char c : worldName.toCharArray()) {
            sb.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' ? c : '_');
        }
        return sb.isEmpty() ? "world" : sb.toString();
    }

    static void save(@Nonnull FoundStrongboxStore store) {
        try {
            store.save();
        } catch (IOException e) {
            LOGGER.atWarning().withCause(e).log("Found strongboxes: could not save %s", store.file());
        }
    }

    // ------------------------------------------------------------------ tiers and blocks

    @Nullable
    public static StrongboxTier tier(@Nullable String id) {
        return LockpickCatalog.get().byId(id);
    }

    /** A tier that can stand in the world: it is loaded and its block exists. */
    public static boolean placeable(@Nullable String tierId) {
        StrongboxTier tier = tier(tierId);
        return tier != null && BlockType.getAssetMap().getAsset(FoundStrongboxRules.blockIdFor(tier.itemId())) != null;
    }

    /** A tier whose held item exists, for sources that give the item. */
    public static boolean itemExists(@Nullable String tierId) {
        StrongboxTier tier = tier(tierId);
        return tier != null && Item.getAssetMap().getAsset(tier.itemId()) != null;
    }

    /** True for any state of any found strongbox block. */
    public static boolean isFoundBlock(@Nullable BlockType type) {
        if (type == null) {
            return false;
        }
        String id = type.getId();
        String base = type.getDefaultStateKey();
        return (id != null && id.contains(BLOCK_PREFIX)) || (base != null && base.contains(BLOCK_PREFIX));
    }

    @Nonnull
    static String baseKey(@Nonnull BlockType type) {
        String base = type.getDefaultStateKey();
        return base != null ? base : type.getId();
    }

    /** The block key a box of this tier and look is placed as. */
    @Nullable
    static String placeKey(@Nonnull StrongboxTier tier, @Nullable String look) {
        BlockType base = BlockType.getAssetMap().getAsset(FoundStrongboxRules.blockIdFor(tier.itemId()));
        if (base == null) {
            return null;
        }
        String state = FoundStrongboxRules.lockedState(look);
        if (state == null) {
            return base.getId();
        }
        String key = base.getBlockKeyForState(state);
        return key != null ? key : base.getId();
    }

    public static long today(@Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        if (store.getResource(WorldTimeResource.getResourceType()) == null) {
            return 0L;
        }
        return VillagerReputationService.currentGameEpochDay(store);
    }

    // ------------------------------------------------------------------ placing

    /**
     * Puts a locked box of this tier and look in the cell, replacing whatever was there, and records it. Null when the
     * feature is off, the chunk is not in memory, the tier cannot stand in the world, or the file cannot be written.
     *
     * @param reservedFor players who may open it first, for {@code reserveMs}; empty for anyone
     */
    @Nullable
    public static FoundStrongbox place(
        @Nonnull World world, int x, int y, int z, @Nonnull String tierId, @Nullable String look, @Nonnull String source,
        @Nonnull List<UUID> reservedFor, long reserveMs, @Nonnull Random random
    ) {
        StrongboxTier tier = tier(tierId);
        FoundStrongboxStore store = store(world);
        if (!enabled() || tier == null || store == null || !ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
            return null;
        }
        String key = placeKey(tier, look);
        if (key == null || !ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, key, random.nextInt(4), 0)) {
            return null;
        }
        FoundStrongbox box = new FoundStrongbox(x, y, z, tier.id(), FoundStrongboxRules.normalLook(look), source, random.nextLong(), today(world));
        if (!reservedFor.isEmpty() && reserveMs > 0) {
            box.reservedFor = new ArrayList<>();
            for (UUID player : reservedFor) {
                box.reservedFor.add(player.toString());
            }
            box.reservedUntilMs = System.currentTimeMillis() + reserveMs;
        }
        try {
            store.put(box);
        } catch (IOException e) {
            LOGGER.atWarning().withCause(e).log("Found strongboxes: could not record the box at %s", box.key());
            ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, 0);
            return null;
        }
        return box;
    }

    /**
     * The box standing in this cell, or null. A record whose block has gone (broken by something else, or replaced)
     * is dropped; a found box block nobody recorded (placed by hand) gets a fresh record so it can still be picked.
     */
    @Nullable
    public static FoundStrongbox boxAt(@Nonnull World world, int x, int y, int z) {
        FoundStrongboxStore store = store(world);
        if (store == null || !ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
            return null;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        FoundStrongbox box = store.at(x, y, z);
        if (!isFoundBlock(type)) {
            if (box != null) {
                try {
                    store.remove(box);
                } catch (IOException e) {
                    LOGGER.atWarning().withCause(e).log("Found strongboxes: could not drop the stale record at %s", box.key());
                }
            }
            return null;
        }
        if (box == null) {
            StrongboxTier tier = tierOfBlock(type);
            if (tier == null) {
                return null;
            }
            String id = type.getId();
            String look = id != null && id.contains("War") ? FoundStrongboxRules.LOOK_WAR
                : id != null && id.contains("Washed") ? FoundStrongboxRules.LOOK_WASHED : FoundStrongboxRules.LOOK_CAMP;
            box = new FoundStrongbox(x, y, z, tier.id(), look, StrongboxSources.TEST, ThreadLocalRandom.current().nextLong(), today(world));
            box.opened = id != null && id.contains("Open");
            box.openedDay = box.placedDay;
            try {
                store.put(box);
            } catch (IOException e) {
                return null;
            }
        }
        return box;
    }

    @Nullable
    static StrongboxTier tierOfBlock(@Nonnull BlockType type) {
        String base = baseKey(type);
        for (StrongboxTier tier : LockpickCatalog.get().tiers()) {
            if (base.equals(FoundStrongboxRules.blockIdFor(tier.itemId()))) {
                return tier;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ who may work it

    @Nonnull
    private static String pickerKey(@Nonnull World world, @Nonnull FoundStrongbox box) {
        return world.getName() + "|" + box.key();
    }

    /** Who is picking this box now, or null. A picker past their time is forgotten. */
    @Nullable
    public static UUID picker(@Nonnull World world, @Nonnull FoundStrongbox box) {
        String key = pickerKey(world, box);
        Picker p = PICKERS.get(key);
        if (p == null) {
            return null;
        }
        if (System.currentTimeMillis() > p.untilMs()) {
            PICKERS.remove(key, p);
            return null;
        }
        return p.player();
    }

    /** Whether the box stands in a town that guards its blocks, and whether the player may open containers there. */
    @Nonnull
    static boolean[] townAccess(@Nonnull World world, @Nonnull FoundStrongbox box, @Nonnull UUID player) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return new boolean[] {false, true};
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownContainingBlock(world.getName(), box.x, box.z);
        if (town == null || !TownTerritoryGuard.isUseProtectionActive(plugin.getConfig().get(), town)) {
            return new boolean[] {false, true};
        }
        return new boolean[] {true, TownTerritoryGuard.playerMayUse(town, player, TownTerritoryGuard.UseKind.CONTAINER)};
    }

    /** May this player start (or go on) picking? On yes the box is theirs until they close the page. */
    @Nonnull
    public static FoundStrongboxRules.Refusal beginPicking(@Nonnull World world, @Nonnull FoundStrongbox box, @Nonnull UUID player) {
        boolean[] access = townAccess(world, box, player);
        FoundStrongboxRules.Refusal refusal = FoundStrongboxRules.mayPick(
            box, player, access[0], access[1], picker(world, box), System.currentTimeMillis());
        if (refusal == FoundStrongboxRules.Refusal.NONE) {
            PICKERS.put(pickerKey(world, box), new Picker(player, System.currentTimeMillis() + PICKER_MS));
        }
        return refusal;
    }

    /** May this player break the box (pry it loose, or break an open one)? */
    @Nonnull
    public static FoundStrongboxRules.Refusal mayBreak(@Nonnull World world, @Nonnull FoundStrongbox box, @Nonnull UUID player) {
        boolean[] access = townAccess(world, box, player);
        return FoundStrongboxRules.mayBreak(box, player, access[0], access[1], picker(world, box), System.currentTimeMillis());
    }

    /** The player closed the page or walked away: the box is free for others. */
    public static void endPicking(@Nonnull World world, int x, int y, int z, @Nonnull UUID player) {
        String key = world.getName() + "|" + x + "," + y + "," + z;
        Picker p = PICKERS.get(key);
        if (p != null && p.player().equals(player)) {
            PICKERS.remove(key, p);
        }
    }

    // ------------------------------------------------------------------ the lock

    /** The box's lock as it stands. Its capacity is fixed by the first picker's level and kept from then on. */
    @Nullable
    public static LockPuzzle lock(@Nonnull World world, @Nonnull FoundStrongbox box, int level) {
        StrongboxTier tier = tier(box.tier);
        FoundStrongboxStore store = store(world);
        if (tier == null || store == null) {
            return null;
        }
        if (box.capacity <= 0) {
            box.capacity = tier.capacity(level);
            save(store);
        }
        return FoundStrongboxRules.replay(tier, box);
    }

    /** Writes one press to disk before anything else sees it. */
    public static void recordPress(@Nonnull World world, @Nonnull FoundStrongbox box, int pin, int height) {
        FoundStrongboxStore store = store(world);
        box.press(pin, height);
        if (store != null) {
            save(store);
        }
    }

    // ------------------------------------------------------------------ opening

    /**
     * Opens the box where it stands: the record says opened first and is saved, then the lid lifts and the loot pops
     * out toward the picker as drops in the world. A box already open gives nothing.
     *
     * @param toward where the loot should fly, usually the picker's position; null for straight up
     * @return what came out, empty when the box was already open or is not known
     */
    @Nonnull
    public static List<StrongboxTier.Drop> open(
        @Nonnull World world, @Nonnull FoundStrongbox box, boolean clean, @Nullable Vector3d toward, @Nonnull Random random
    ) {
        return open(world, box, clean, toward, random, null);
    }

    /** The same, also handing back the item entities that popped out (for the server check). */
    @Nonnull
    public static List<StrongboxTier.Drop> open(
        @Nonnull World world, @Nonnull FoundStrongbox box, boolean clean, @Nullable Vector3d toward, @Nonnull Random random,
        @Nullable List<Ref<EntityStore>> spawned
    ) {
        StrongboxTier tier = tier(box.tier);
        FoundStrongboxStore store = store(world);
        if (tier == null || store == null || box.opened) {
            return List.of();
        }
        box.opened = true;
        box.openedDay = today(world);
        box.reservedFor = null;
        box.reservedUntilMs = 0L;
        save(store);
        PICKERS.remove(pickerKey(world, box));
        List<StrongboxTier.Drop> drops = tier.rollLoot(random, clean, LockpickCatalog.GOLD_ITEM, LockpickService::itemExists);
        setOpenState(world, box);
        spawnDrops(world, box, drops, toward, random, spawned);
        // The lid's creak. The page adds the strongbox's own burst.
        playAt(world, LID_SOUND, box.x + 0.5, box.y + 0.5, box.z + 0.5);
        return drops;
    }

    /** Swings the lid: the block's open state for its look, keeping its rotation. */
    static boolean setOpenState(@Nonnull World world, @Nonnull FoundStrongbox box) {
        if (!ChunkSectionBlockUtil.isChunkInMemory(world, box.x, box.z)) {
            return false;
        }
        BlockType current = ChunkSectionBlockUtil.blockType(world, box.x, box.y, box.z);
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, box.x, box.y, box.z);
        if (!isFoundBlock(current) || section == null) {
            return false;
        }
        String state = FoundStrongboxRules.openState(box.look);
        if (current.getBlockKeyForState(state) == null) {
            return false;
        }
        BlockOperations.setBlockInteractionState(world.getChunkStore(), section, box.x, box.y, box.z, current, state, false);
        BlockType after = ChunkSectionBlockUtil.blockType(world, box.x, box.y, box.z);
        return after != null && after.getId() != null && after.getId().contains("Open");
    }

    private static void spawnDrops(
        @Nonnull World world, @Nonnull FoundStrongbox box, @Nonnull List<StrongboxTier.Drop> drops, @Nullable Vector3d toward,
        @Nonnull Random random, @Nullable List<Ref<EntityStore>> spawned
    ) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        double cx = box.x + 0.5;
        double cz = box.z + 0.5;
        double dx = toward == null ? 0 : toward.x - cx;
        double dz = toward == null ? 0 : toward.z - cz;
        double len = Math.hypot(dx, dz);
        double fx = len < 1.0e-3 ? 0 : dx / len;
        double fz = len < 1.0e-3 ? 0 : dz / len;
        for (StrongboxTier.Drop drop : drops) {
            ItemStack stack = new ItemStack(drop.itemId(), drop.count());
            if (!stack.isValid()) {
                LOGGER.atWarning().log("Found strongboxes: %s is not an item, left out of the drops", drop.itemId());
                continue;
            }
            // Out of the open lid, up and toward the picker, each a little apart.
            float spread = (float) ((random.nextDouble() - 0.5) * 1.2);
            float vx = (float) (fx * 2.6 - fz * spread);
            float vz = (float) (fz * 2.6 + fx * spread);
            float vy = 4.5F + random.nextFloat();
            Holder<EntityStore> holder = ItemComponent.generateItemDrop(
                store, stack, new Vector3d(cx, box.y + 0.8, cz), new Rotation3f(0.0F, random.nextFloat() * 6.28F, 0.0F), vx, vy, vz);
            if (holder == null) {
                LOGGER.atWarning().log("Found strongboxes: no item entity could be made for %s", stack);
                continue;
            }
            Ref<EntityStore> ref = store.addEntity(holder, AddReason.SPAWN);
            if (ref == null) {
                LOGGER.atWarning().log("Found strongboxes: the world refused the drop of %s at %s", stack, box.key());
            } else if (spawned != null) {
                spawned.add(ref);
            }
        }
    }

    static void playAt(@Nonnull World world, @Nonnull String soundId, double x, double y, double z) {
        int index = SoundEvent.getAssetMap().getIndex(soundId);
        if (index == Integer.MIN_VALUE || index < 0) {
            return;
        }
        SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, x, y, z, world.getEntityStore().getStore());
    }

    /** The middle of the box, for effects. */
    @Nonnull
    public static Vector3d centre(@Nonnull FoundStrongbox box) {
        return new Vector3d(box.x + 0.5, box.y + 0.45, box.z + 0.5);
    }

    // ------------------------------------------------------------------ breaking and crumbling

    /** The box was broken (pried loose when locked, or broken open): forget it. */
    public static void broken(@Nonnull World world, int x, int y, int z) {
        FoundStrongboxStore store = store(world);
        FoundStrongbox box = store == null ? null : store.at(x, y, z);
        if (box == null) {
            return;
        }
        PICKERS.remove(pickerKey(world, box));
        try {
            store.remove(box);
        } catch (IOException e) {
            LOGGER.atWarning().withCause(e).log("Found strongboxes: could not forget the box at %s", box.key());
        }
    }

    /**
     * Open boxes crumble at the first dawn after they were opened. Boxes in chunks that are not in memory wait for
     * a later pass. Returns how many crumbled.
     */
    public static int crumble(@Nonnull World world, long today) {
        FoundStrongboxStore store = store(world);
        if (store == null) {
            return 0;
        }
        int crumbled = 0;
        for (FoundStrongbox box : store.boxes()) {
            if (!FoundStrongboxRules.crumbles(box, today) || !ChunkSectionBlockUtil.isChunkInMemory(world, box.x, box.z)) {
                continue;
            }
            if (isFoundBlock(ChunkSectionBlockUtil.blockType(world, box.x, box.y, box.z))) {
                ChunkSectionBlockUtil.setBlockEmpty(world, box.x, box.y, box.z, 0);
                Vector3d at = centre(box);
                ParticleUtil.spawnParticleEffect(CRUMBLE_DUST, at, world.getEntityStore().getStore());
                playAt(world, CRUMBLE_SOUND, at.x, at.y, at.z);
            }
            PICKERS.remove(pickerKey(world, box));
            try {
                store.remove(box);
                crumbled++;
            } catch (IOException e) {
                LOGGER.atWarning().withCause(e).log("Found strongboxes: could not forget the crumbled box at %s", box.key());
            }
        }
        return crumbled;
    }

    /** Players standing within {@code radius} blocks of a point, for reserving a war chest. */
    @Nonnull
    public static List<UUID> playersNear(@Nonnull World world, @Nonnull Vector3d at, double radius) {
        List<UUID> out = new ArrayList<>();
        for (var playerRef : world.getPlayerRefs()) {
            Ref<EntityStore> ref = playerRef.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            TransformComponent tc = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (tc != null && tc.getPosition().distance(at) <= radius) {
                out.add(playerRef.getUuid());
            }
        }
        return out;
    }
}
