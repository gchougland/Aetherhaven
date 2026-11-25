package com.hexvane.aetherhaven.lockpick.found;

import com.hexvane.aetherhaven.lockpick.LockPuzzle;
import com.hexvane.aetherhaven.lockpick.LockpickCatalog;
import com.hexvane.aetherhaven.lockpick.StrongboxTier;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockGathering;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * {@code /ah test strongboxfound}: found strongboxes on real blocks. Run it, restart the server, run it again.
 *
 * <p>The first run places a box of every tier in every look and reads each block back, opens one through the service
 * and counts the item drops that came out, checks the open box gives no second loot and that only a locked box pries
 * loose as the held item, checks a reserved box and one picker at a time, crumbles the open box at a later dawn, and
 * leaves a half-picked box whose pins are written to the file, read back from disk at once. The second run finds that
 * box after the restart and compares its pins with the same presses played on a fresh lock of the same seed, then
 * opens it and clears the test ground.
 */
public final class FoundStrongboxCheckCommand extends AbstractAsyncCommand {
    static final int X0 = 104;
    static final int Z0 = 104;
    static final int Y = 236;
    static final long RESTART_SEED = 20261125L;
    static final String GROUND = "Soil_Dirt";
    private static final UUID ALICE = new UUID(0L, 0xA11CEL);
    private static final UUID BRAM = new UUID(0L, 0xB4A3L);
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String[] LOOKS = {FoundStrongboxRules.LOOK_CAMP, FoundStrongboxRules.LOOK_WASHED, FoundStrongboxRules.LOOK_WAR};

    public FoundStrongboxCheckCommand() {
        super("strongboxfound", "Check found strongboxes on real blocks across a restart (run twice)");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        World world = Universe.get().getDefaultWorld();
        if (world == null) {
            report(ctx, "Found strongbox check: FAIL at setup: no default world");
            return CompletableFuture.completedFuture(null);
        }
        // First wake the test column (no player stands there), then run a second later, once it simulates: an entity
        // added to a column that does not simulate is kept in the chunk and leaves the world until a player comes.
        CompletableFuture<?> wake = world.getChunkStore().getChunkSectionReferenceAsync(
            X0 >> 5, Y >> 5, Z0 >> 5, com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags.SET_TICKING);
        return wake.thenApplyAsync(ignored -> {
            try {
                return run(world);
            } catch (CheckFailed failed) {
                return "Found strongbox check: FAIL at " + failed.stage + ": " + failed.getMessage();
            } catch (RuntimeException e) {
                LOGGER.atWarning().withCause(e).log("Found strongbox check failed");
                return "Found strongbox check: FAIL at run: " + e;
            }
        }, CompletableFuture.delayedExecutor(1500, java.util.concurrent.TimeUnit.MILLISECONDS, world)).handle((result, error) -> {
            report(ctx, error != null ? "Found strongbox check: FAIL at run: " + error : result);
            return null;
        });
    }

    private static void report(@Nonnull CommandContext ctx, @Nonnull String text) {
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log(text);
    }

    @Nonnull
    static String run(@Nonnull World world) {
        require(FoundStrongboxService.enabled(), "feature", "the Lockpicking pack is not loaded");
        List<StrongboxTier> tiers = LockpickCatalog.get().tiers();
        require(tiers.size() >= 3, "tables", tiers.size() + " strongbox tiers loaded");
        FoundStrongboxStore store = FoundStrongboxService.store(world);
        require(store != null, "store", "the strongbox file of the default world cannot be read");
        ChunkSectionBlockUtil.loadBlockChunk(world, X0, Z0);
        require(ChunkSectionBlockUtil.isChunkInMemory(world, X0, Z0), "setup", "the test chunk did not load");
        // No player stands here, so make the column simulate as it would round a picker: entities may live in it.
        ChunkSectionBlockUtil.resolveTickingChunk(world, X0, Z0);
        FoundStrongbox restart = store.at(restartX(), Y, Z0);
        return restart == null ? firstRun(world, store, tiers) : secondRun(world, store, restart);
    }

    static int restartX() {
        return X0 + 6;
    }

    // ------------------------------------------------------------------ first run

    @Nonnull
    private static String firstRun(@Nonnull World world, @Nonnull FoundStrongboxStore store, @Nonnull List<StrongboxTier> tiers) {
        for (int x = X0 - 1; x <= X0 + 7; x++) {
            for (int z = Z0 - 1; z <= Z0 + 3; z++) {
                ChunkSectionBlockUtil.setBlockByKey(world, x, Y - 1, z, GROUND, 0, 0);
                for (int y = Y; y <= Y + 2; y++) {
                    ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, 0);
                }
            }
        }
        Random random = new Random(7L);
        // Every tier in every look, read back from the block.
        int placed = 0;
        for (int t = 0; t < 3; t++) {
            StrongboxTier tier = tiers.get(t);
            for (int l = 0; l < LOOKS.length; l++) {
                FoundStrongbox box = FoundStrongboxService.place(world, X0 + t, Y, Z0 + l, tier.id(), LOOKS[l], StrongboxSources.TEST,
                    List.of(), 0L, random);
                require(box != null, "place", tier.id() + " " + LOOKS[l] + " was not placed");
                BlockType type = ChunkSectionBlockUtil.blockType(world, box.x, box.y, box.z);
                String id = type == null ? "" : type.getId();
                require(FoundStrongboxService.isFoundBlock(type) && id.contains(tier.itemId().substring("Aetherhaven_Strongbox_".length())),
                    "place", tier.id() + " " + LOOKS[l] + " reads back as " + id);
                String state = FoundStrongboxRules.lockedState(LOOKS[l]);
                require(state == null ? !id.contains("State") : id.contains(state), "look", LOOKS[l] + " reads back as " + id);
                placed++;
            }
        }
        // Only a locked box pries loose as the held strongbox; an open one gives no strongbox.
        for (StrongboxTier tier : tiers.subList(0, 3)) {
            BlockType locked = BlockType.getAssetMap().getAsset(FoundStrongboxRules.blockIdFor(tier.itemId()));
            require(locked != null, "pry", "no block for " + tier.id());
            require(tier.itemId().equals(breakingItem(locked)), "pry", tier.id() + " pries loose as " + breakingItem(locked));
            for (String look : LOOKS) {
                String lockedKey = FoundStrongboxRules.lockedState(look) == null ? locked.getId() : locked.getBlockKeyForState(FoundStrongboxRules.lockedState(look));
                BlockType lookLocked = lockedKey == null ? null : BlockType.getAssetMap().getAsset(lockedKey);
                require(lookLocked != null && tier.itemId().equals(breakingItem(lookLocked)), "pry", tier.id() + " " + look + " locked pries loose as "
                    + (lookLocked == null ? "nothing" : breakingItem(lookLocked)));
                String openKey = locked.getBlockKeyForState(FoundStrongboxRules.openState(look));
                BlockType open = openKey == null ? null : BlockType.getAssetMap().getAsset(openKey);
                require(open != null, "pry", tier.id() + " has no " + FoundStrongboxRules.openState(look) + " state");
                require(!tier.itemId().equals(breakingItem(open)), "pry", "an open " + tier.id() + " " + look + " box breaks into a fresh strongbox");
            }
        }
        // Who may pick: a reserved box, then one picker at a time.
        FoundStrongbox war = store.at(X0 + 1, Y, Z0 + 2);
        require(war != null, "reserve", "the iron war chest has no record");
        war.reservedFor = new ArrayList<>(List.of(ALICE.toString()));
        war.reservedUntilMs = System.currentTimeMillis() + 60_000L;
        require(FoundStrongboxService.beginPicking(world, war, BRAM) == FoundStrongboxRules.Refusal.RESERVED, "reserve",
            "a box reserved for another player let Bram pick");
        require(FoundStrongboxService.beginPicking(world, war, ALICE) == FoundStrongboxRules.Refusal.NONE, "reserve",
            "the player it was reserved for could not pick");
        war.reservedUntilMs = 0L;
        require(FoundStrongboxService.beginPicking(world, war, BRAM) == FoundStrongboxRules.Refusal.BUSY, "busy",
            "a second picker was let in while Alice works the lock");
        FoundStrongboxService.endPicking(world, war.x, war.y, war.z, ALICE);
        require(FoundStrongboxService.beginPicking(world, war, BRAM) == FoundStrongboxRules.Refusal.NONE, "busy",
            "the lock stayed busy after Alice left");
        FoundStrongboxService.endPicking(world, war.x, war.y, war.z, BRAM);

        // Open the iron camp box through the service: pick every pin, then open it where it stands.
        FoundStrongbox target = store.at(X0 + 1, Y, Z0);
        require(target != null, "open", "the iron box has no record");
        LockPuzzle lock = FoundStrongboxService.lock(world, target, 1);
        require(lock != null, "open", "no lock for the iron box");
        int presses = pickAll(world, target, lock.pins(), lock.heights(), 1);
        LockPuzzle picked = FoundStrongboxService.lock(world, target, 1);
        require(picked != null && picked.opened(), "open", "the lock is not open after " + presses + " presses");
        List<Ref<EntityStore>> spawned = new ArrayList<>();
        List<StrongboxTier.Drop> drops = FoundStrongboxService.open(world, target, picked.clean(), null, new Random(11L), spawned);
        require(!drops.isEmpty(), "open", "nothing came out of the box");
        // Count the item entities that popped out, read back from the store, then take them away again.
        Store<EntityStore> entities = world.getEntityStore().getStore();
        int dropEntities = 0;
        int dropItems = 0;
        int lootItems = 0;
        for (StrongboxTier.Drop drop : drops) {
            lootItems += drop.count();
        }
        int validRefs = 0;
        for (Ref<EntityStore> ref : spawned) {
            if (ref.isValid()) validRefs++;
        }
        String spawnFacts = spawned.size() + " spawned, " + validRefs + " valid";
        for (Ref<EntityStore> ref : spawned) {
            ItemComponent item = ref.isValid() ? entities.getComponent(ref, ItemComponent.getComponentType()) : null;
            TransformComponent at = ref.isValid() ? entities.getComponent(ref, TransformComponent.getComponentType()) : null;
            if (item != null && item.getItemStack() != null && at != null && at.getPosition().distance(target.x + 0.5, target.y + 0.5, target.z + 0.5) < 3.0) {
                dropEntities++;
                dropItems += item.getItemStack().getQuantity();
            }
            if (ref.isValid()) {
                entities.removeEntity(ref, RemoveReason.REMOVE);
            }
        }
        require(dropEntities == drops.size() && dropItems == lootItems, "drops", dropEntities + " item entities with " + dropItems
            + " items by the box (" + spawnFacts + "), the loot was " + drops.size() + " stacks of " + lootItems + " items");
        BlockType opened = ChunkSectionBlockUtil.blockType(world, target.x, target.y, target.z);
        require(opened != null && opened.getId().contains("Open"), "open", "the block reads " + (opened == null ? "nothing" : opened.getId())
            + " after opening, not its Open state");
        require(FoundStrongboxService.open(world, target, true, null, new Random(12L)).isEmpty(), "open", "the box opened twice");
        require(FoundStrongboxService.beginPicking(world, target, ALICE) == FoundStrongboxRules.Refusal.OPENED, "open",
            "an open box can be picked again");
        // Where a raid's war chests go: a grass tuft on the ground is pushed aside, the box never sits on the plant.
        ChunkSectionBlockUtil.setBlockByKey(world, X0 + 4, Y, Z0 + 2, "Plant_Grass_Lush_Short", 0, 0);
        int[] spot = FoundStrongboxSources.findSpot(world, X0 + 4, Y, Z0 + 2);
        require(spot != null && spot[0] == X0 + 4 && spot[1] == Y && spot[2] == Z0 + 2, "spot", "a raider falling in grass gave "
            + (spot == null ? "no spot" : spot[0] + "," + spot[1] + "," + spot[2]));
        int chests = FoundStrongboxSources.placeWarChests(world, new Vector3d(X0 + 4.5, Y + 0.2, Z0 + 2.5), List.of("gilded", "iron"), 48, 300_000L);
        BlockType warChest = ChunkSectionBlockUtil.blockType(world, X0 + 4, Y, Z0 + 2);
        require(chests == 2 && warChest != null && warChest.getId().contains("War"), "raid", chests + " war chests placed, the first reads "
            + (warChest == null ? "nothing" : warChest.getId()));
        // The half-picked box for the restart: a fixed seed and fixed presses, written to disk.
        FoundStrongbox half = FoundStrongboxService.place(world, restartX(), Y, Z0, tiers.get(2).id(), FoundStrongboxRules.LOOK_WAR,
            StrongboxSources.TEST, List.of(), 0L, random);
        require(half != null, "restart", "the half-picked box was not placed");
        half.seed = RESTART_SEED;
        FoundStrongboxService.save(store);
        LockPuzzle before = FoundStrongboxService.lock(world, half, 1);
        require(before != null, "restart", "no lock for the gilded box");
        halfPick(world, half, before.pins(), before.heights());
        LockPuzzle now = FoundStrongboxService.lock(world, half, 1);
        require(now != null && now.setCount() > 0 && !now.opened(), "restart", "the half-picked lock is " + describe(now));
        String snapshot = describe(now);
        // Read the file back from disk now, as a restart would.
        FoundStrongboxService.forgetMemory();
        FoundStrongboxStore reread = FoundStrongboxService.store(world);
        FoundStrongbox again = reread == null ? null : reread.at(restartX(), Y, Z0);
        LockPuzzle fromDisk = again == null ? null : FoundStrongboxService.lock(world, again, 1);
        require(fromDisk != null && snapshot.equals(describe(fromDisk)), "file", "read back from disk the lock is " + describe(fromDisk)
            + ", expected " + snapshot);
        // Crumble: the open box at a later dawn.
        FoundStrongbox openBox = reread.at(X0 + 1, Y, Z0);
        require(openBox != null && openBox.opened, "crumble", "the open box record is gone before dawn");
        int crumbled = FoundStrongboxService.crumble(world, openBox.openedDay);
        require(crumbled == 0, "crumble", "an open box crumbled on the day it was opened");
        crumbled = FoundStrongboxService.crumble(world, openBox.openedDay + 1);
        require(crumbled == 1 && reread.at(X0 + 1, Y, Z0) == null, "crumble", crumbled + " boxes crumbled at the next dawn, expected 1");
        require(ChunkSectionBlockUtil.blockId(world, X0 + 1, Y, Z0) == BlockType.EMPTY_ID, "crumble", "the crumbled box left its block");
        return "Found strongbox check: PASS (first run). " + placed + " boxes placed and read back (3 tiers x camp, washed, war); "
            + "the iron box opened through the service after " + presses + " presses, its block now Open, " + dropEntities
            + " item drops (" + dropItems + " items) popped out by the box, matching the loot; no second open; only locked states"
            + " pry loose as the held strongbox; a reserved box and a busy lock refused the other player; a raid left 2 war chests,"
            + " the first pushing aside a grass tuft; the open box crumbled"
            + " at the next dawn and not before; the half-picked gilded box (" + snapshot + ") read back the same from disk."
            + " Restart the server and run it again.";
    }

    // ------------------------------------------------------------------ second run

    @Nonnull
    private static String secondRun(@Nonnull World world, @Nonnull FoundStrongboxStore store, @Nonnull FoundStrongbox half) {
        BlockType type = ChunkSectionBlockUtil.blockType(world, half.x, half.y, half.z);
        require(FoundStrongboxService.isFoundBlock(type) && type.getId().contains("War"), "restart",
            "after the restart the block reads " + (type == null ? "nothing" : type.getId()));
        StrongboxTier tier = FoundStrongboxService.tier(half.tier);
        require(tier != null && half.seed == RESTART_SEED, "restart", "the record lost its tier or seed");
        LockPuzzle kept = FoundStrongboxService.lock(world, half, 1);
        // The same presses on a fresh lock of the same seed, kept nowhere but here.
        LockPuzzle fresh = new LockPuzzle(tier.pins(), tier.heights(), tier.capacity(1), RESTART_SEED);
        halfPickOn(fresh);
        require(kept != null && describe(kept).equals(describe(fresh)) && kept.setCount() > 0, "restart",
            "after the restart the lock is " + describe(kept) + ", the same presses on a fresh lock give " + describe(fresh));
        String keptText = describe(kept);
        int presses = pickAll(world, half, kept.pins(), kept.heights(), 1);
        LockPuzzle done = FoundStrongboxService.lock(world, half, 1);
        require(done != null && done.opened(), "finish", "the kept lock did not open with " + presses + " more presses");
        List<StrongboxTier.Drop> drops = FoundStrongboxService.open(world, half, done.clean(), null, new Random(3L));
        require(!drops.isEmpty(), "finish", "nothing came out of the kept box");
        // Clear the test ground.
        for (FoundStrongbox box : store.boxes()) {
            if (box.x >= X0 - 1 && box.x <= X0 + 7 && box.z >= Z0 - 1 && box.z <= Z0 + 3 && box.y == Y) {
                ChunkSectionBlockUtil.setBlockEmpty(world, box.x, box.y, box.z, 0);
                try {
                    store.remove(box);
                } catch (IOException e) {
                    throw new CheckFailed("cleanup", "could not remove a test box: " + e);
                }
            }
        }
        return "Found strongbox check: PASS (second run, after restart). The half-picked gilded war chest stood where it was with"
            + " its pins kept (" + keptText + "), the same as the same presses on a fresh lock of its seed; " + presses
            + " more presses opened it and " + drops.size() + " loot stacks came out. Test ground cleared.";
    }

    // ------------------------------------------------------------------ helpers

    /** Presses until every pin is set, recording each press through the service. Returns the presses made. */
    static int pickAll(@Nonnull World world, @Nonnull FoundStrongbox box, int pins, int heights, int level) {
        int presses = 0;
        for (int guard = 0; guard < 200; guard++) {
            LockPuzzle lock = FoundStrongboxService.lock(world, box, level);
            if (lock == null || lock.opened()) {
                return presses;
            }
            int[] next = nextPress(lock, pins, heights, -1);
            if (next == null) {
                return presses;
            }
            FoundStrongboxService.recordPress(world, box, next[0], next[1]);
            presses++;
        }
        return presses;
    }

    /** The fixed presses of the restart box: pins 0 and 1 found from the bottom up. */
    static void halfPick(@Nonnull World world, @Nonnull FoundStrongbox box, int pins, int heights) {
        for (int pin = 0; pin < 2; pin++) {
            for (int h = 1; h <= heights; h++) {
                LockPuzzle lock = FoundStrongboxService.lock(world, box, 1);
                if (lock == null || lock.isSet(pin)) {
                    break;
                }
                if (lock.canProbe(pin, h)) {
                    FoundStrongboxService.recordPress(world, box, pin, h);
                }
            }
        }
    }

    /** {@link #halfPick} on a lock in memory. */
    static void halfPickOn(@Nonnull LockPuzzle lock) {
        for (int pin = 0; pin < 2; pin++) {
            for (int h = 1; h <= lock.heights(); h++) {
                if (lock.isSet(pin)) {
                    break;
                }
                if (lock.canProbe(pin, h)) {
                    lock.probe(pin, h);
                }
            }
        }
    }

    @Nullable
    private static int[] nextPress(@Nonnull LockPuzzle lock, int pins, int heights, int skip) {
        for (int pin = 0; pin < pins; pin++) {
            if (lock.isSet(pin) || pin == skip) {
                continue;
            }
            for (int h = 1; h <= heights; h++) {
                if (lock.canProbe(pin, h)) {
                    return new int[] {pin, h};
                }
            }
        }
        return null;
    }

    @Nonnull
    static String describe(@Nullable LockPuzzle lock) {
        if (lock == null) {
            return "none";
        }
        StringBuilder set = new StringBuilder();
        for (int pin = 0; pin < lock.pins(); pin++) {
            set.append(lock.isSet(pin) ? 'S' : lock.isFound(pin) ? 's' : '.');
        }
        return "pins " + set + ", tension " + lock.tension() + "/" + lock.capacity() + ", " + lock.brokenPicks() + " broken, "
            + lock.beats() + " presses";
    }

    @Nullable
    static String breakingItem(@Nonnull BlockType type) {
        BlockGathering gathering = type.getGathering();
        return gathering == null || gathering.getBreaking() == null ? null : gathering.getBreaking().getItemId();
    }

    private static void require(boolean ok, @Nonnull String stage, @Nonnull String message) {
        if (!ok) {
            throw new CheckFailed(stage, message);
        }
    }

    static final class CheckFailed extends RuntimeException {
        final String stage;

        CheckFailed(@Nonnull String stage, @Nonnull String message) {
            super(message);
            this.stage = stage;
        }
    }
}
