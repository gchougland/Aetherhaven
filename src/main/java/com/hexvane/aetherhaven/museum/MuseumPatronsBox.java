package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionPasteOps;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The Patrons' Box (m2-box6): a box in the rotunda that the patrons fill with gold coins once a home-world day, more
 * the more of the collection is on show. The coins wait in the town record ({@code TownMuseum.patronsCoins}) up to the
 * box's cap, whether the galleries are loaded or not; a member presses Use on the box to take them.
 *
 * <p>Threads: the record is read and written on the town's HOME world thread only; the box block and the collector's
 * pack on the interior's thread. A collection follows the take-back order (m2-fix-give, D6): the home thread checks and
 * reserves, the coins go into the pack and the pack's file is written, then the record loses exactly those coins (and
 * owes what did not fit) and is saved, then the box shows its new state.
 */
public final class MuseumPatronsBox {
    public static final String USE_TYPE = "AetherhavenMuseumPatronsBoxUse";
    static final String L = "aetherhaven_museum_box.";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** The room task runs every two seconds; the box is brought up to date every this many of them. */
    private static final int REFRESH_EVERY_TICKS = 5;
    private static final Map<UUID, Integer> TICKS = new ConcurrentHashMap<>();

    private MuseumPatronsBox() {}

    /** What the box holds right now, for the page, the hint lines and the checks. */
    public record Box(int coins, int daily, int cap, int state, int shown, int completedWings, long today) {}

    /** What one press did. {@code refusal} is null when coins were collected. */
    public record Outcome(int collected, int owed, @Nullable String refusal) {
        static Outcome refused(String why) {
            return new Outcome(0, 0, why);
        }
    }

    /** Called once from MuseumBootstrap.register. */
    static void register(@Nonnull AetherhavenPlugin core) {
        var interactions = core.getCodecRegistry(com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction.CODEC);
        interactions.register(USE_TYPE, Use.class, Use.CODEC);
        MuseumRoomTask.addListener(new Keeper());
        MuseumPatronsBoxCheck.register();
    }

    // ------------------------------------------------------------------------------------------------ the record

    /** The daily rate of this collection as it stands. Any thread on a snapshot; the home thread on the live record. */
    public static int daily(@Nullable TownMuseum museum) {
        MuseumCatalog catalog = MuseumCatalog.current();
        return MuseumPatronsBoxTuning.current().dailyCoins(MuseumPolicy.donatedTotal(museum, catalog.wings()), catalog.totalExhibits(), completedWings(museum));
    }

    static int completedWings(@Nullable TownMuseum museum) {
        if (museum == null) {
            return 0;
        }
        int done = 0;
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            TownMuseum.WingState state = museum.peekWing(wing.id());
            if (!wing.exhibits().isEmpty() && state != null && state.completed()) {
                done++;
            }
        }
        return done;
    }

    /**
     * HOME thread, live record. Brings the box up to {@code today}: every day since it was last brought up to date pays
     * today's rate, up to the cap. The first read only stamps the day (no back pay). A clock that went back pays nothing
     * and is followed from its new day. Returns true when the record changed (the caller saves it).
     */
    static boolean accrueTo(@Nonnull TownMuseum museum, long today) {
        Long last = museum.patronsDay();
        if (last == null || today < last) {
            museum.setPatronsDay(today);
            return true;
        }
        if (today == last) {
            return false;
        }
        MuseumPatronsBoxTuning tuning = MuseumPatronsBoxTuning.current();
        int daily = daily(museum);
        int before = museum.patronsCoins();
        int after = MuseumPatronsBoxTuning.accrued(before, last, today, daily, tuning.cap(daily));
        museum.setPatronsCoins(after);
        museum.setPatronsDay(today);
        if (after != before) {
            LOG.atInfo().log("Museum patrons' box: %s day(s) at %s coins a day, %s -> %s waiting", today - last, daily, before, after);
        }
        return true;
    }

    /** HOME thread. The box of a town brought up to today's home day, the record marked changed when it moved. */
    @Nullable
    static Box readNow(@Nonnull World home, @Nonnull UUID townId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        if (town == null) {
            return null;
        }
        long today = VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore());
        MuseumWanted.noteHomeDay(townId, today);
        TownMuseum museum = town.getMuseum();
        if (accrueTo(museum, today)) {
            tm.markDirty(town);
        }
        return boxOf(museum, today);
    }

    /** The box as a record says it is (no accrual). */
    @Nonnull
    static Box boxOf(@Nullable TownMuseum museum, long today) {
        MuseumPatronsBoxTuning tuning = MuseumPatronsBoxTuning.current();
        int daily = daily(museum);
        int cap = tuning.cap(daily);
        int coins = museum == null ? 0 : museum.patronsCoins();
        return new Box(coins, daily, cap, tuning.stateIndex(coins, cap), MuseumPolicy.donatedTotal(museum, MuseumCatalog.current().wings()),
            completedWings(museum), today);
    }

    // ------------------------------------------------------------------------------------------------ the block

    /** The box's cell in a town's interior, or null when this layout has none. */
    @Nullable
    static int[] cell() {
        int[] origin = MuseumInteriorLayout.current().origin();
        int[] cell = MuseumPatronsBoxTuning.current().cell();
        return origin == null ? null : new int[] {origin[0] + cell[0], origin[1] + cell[1], origin[2] + cell[2]};
    }

    /** Interior thread. The block id standing in the box's cell, or null when the section is not loaded. */
    @Nullable
    static String blockAt(@Nonnull World interior) {
        int[] at = cell();
        if (at == null || ChunkSectionBlockUtil.blockSectionAt(interior, at[0], at[1], at[2]) == null) {
            return null;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(interior, at[0], at[1], at[2]);
        return type == null ? null : type.getId();
    }

    /** Interior thread. The same, loading the box's column from disk first when it is not in memory (the checks). */
    @Nullable
    static String blockAtLoading(@Nonnull World interior) {
        int[] at = cell();
        if (at != null) {
            ChunkSectionBlockUtil.loadBlockChunk(interior, at[0], at[2]);
        }
        return blockAt(interior);
    }

    /**
     * Interior thread. Shows a state on the box: writes only when the cell holds another look of the box (a cell holding
     * anything else is left alone, with one log line), keeping the box's turn. True when a block was written.
     */
    static boolean show(@Nonnull World interior, int state) {
        int[] at = cell();
        MuseumPatronsBoxTuning tuning = MuseumPatronsBoxTuning.current();
        if (at == null || state < 0 || state >= tuning.states().size()) {
            return false;
        }
        String now = blockAt(interior);
        String want = tuning.states().get(state).block();
        if (now == null || want.equals(now)) {
            return false;
        }
        if (!tuning.isBoxBlock(now)) {
            LOG.atFine().log("Museum patrons' box: %s holds %s, not the box; left alone", interior.getName(), now);
            return false;
        }
        int rotation = ChunkSectionBlockUtil.rotationIndex(interior, at[0], at[1], at[2]);
        return ChunkSectionBlockUtil.setBlockByKey(interior, at[0], at[1], at[2], want, rotation, ConstructionPasteOps.SET_BLOCK_SETTINGS_PLACE);
    }

    /** Any thread. Reads the box on the home thread and shows its state in the interior. */
    @Nonnull
    static CompletableFuture<Box> refresh(@Nonnull World interior, @Nonnull UUID townId) {
        World home = MuseumInteriorService.homeOf(townId);
        if (home == null) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.supplyAsync(() -> readNow(home, townId), home).thenCompose(box -> {
            if (box == null || !interior.isAlive()) {
                return CompletableFuture.completedFuture(box);
            }
            return CompletableFuture.supplyAsync(() -> {
                show(interior, box.state());
                return box;
            }, interior);
        });
    }

    // ------------------------------------------------------------------------------------------------ collecting

    /** Reservation key: one collection per town at a time. */
    static String reservationKey(@Nonnull UUID townId) {
        return townId + ":patrons_box";
    }

    /** Any thread. A press on the box by this taker in this interior. */
    @Nonnull
    static CompletableFuture<Outcome> collect(@Nonnull World interior, @Nonnull MuseumDonations.Donor taker, @Nonnull UUID townId) {
        World home = MuseumInteriorService.homeOf(townId);
        if (home == null || !townId.equals(MuseumInteriorService.townIdOf(interior))) {
            taker.tell(Message.translation(L + "noTown"));
            return CompletableFuture.completedFuture(Outcome.refused("no loaded town owns these galleries"));
        }
        MuseumInteriorLifecycle.touch(townId);
        String key = reservationKey(townId);
        CompletableFuture<int[]> decided;
        try {
            decided = CompletableFuture.supplyAsync(() -> decide(home, townId, taker, key), home);
        } catch (RuntimeException refused) {
            taker.tell(Message.translation(L + "noTown"));
            return CompletableFuture.completedFuture(Outcome.refused("the town's world takes no work"));
        }
        return decided.thenCompose(amount -> {
            if (amount == null) {
                return CompletableFuture.completedFuture(Outcome.refused("refused at the town"));
            }
            int coins = amount[0];
            // Step 2, interior: the coins into the pack and the pack's file written now.
            CompletableFuture<Integer> given;
            try {
                given = CompletableFuture.supplyAsync(() -> giveNow(taker, coins), interior);
            } catch (RuntimeException closed) {
                given = CompletableFuture.completedFuture(0);
            }
            return given.exceptionally(error -> {
                LOG.atWarning().withCause(error).log("Museum patrons' box: the hand-over to %s failed before the coins reached the pack", taker.name());
                return 0;
            }).thenCompose(inPack -> {
                // Step 3, home: exactly these coins leave the box; what did not reach the pack is owed in the same change.
                CompletableFuture<Box> recorded;
                try {
                    recorded = CompletableFuture.supplyAsync(() -> record(home, townId, taker, coins, inPack), home);
                } catch (RuntimeException refused) {
                    recorded = CompletableFuture.failedFuture(refused);
                }
                return recorded.thenCompose(box -> {
                    // Step 4, interior: the box's new look, the sound and the sparkle, the line; the key released.
                    try {
                        return CompletableFuture.supplyAsync(() -> finish(interior, taker, box, coins, inPack, key), interior);
                    } catch (RuntimeException closed) {
                        MuseumDonations.release(key);
                        return CompletableFuture.completedFuture(new Outcome(coins, coins - inPack, null));
                    }
                }).exceptionally(error -> {
                    MuseumDonations.release(key);
                    if (inPack > 0) {
                        LOG.atSevere().withCause(error).log("Museum patrons' box in town %s: %s coins are in %s's pack but the box could not be emptied", townId, inPack, taker.name());
                        return new Outcome(inPack, 0, null);
                    }
                    taker.tell(Message.translation(L + "noTown"));
                    return Outcome.refused("the record could not be changed; nothing moved");
                });
            });
        }).exceptionally(error -> {
            // No release here: whatever failed, this press either never took the key or released it on its own path.
            LOG.atWarning().withCause(error).log("Museum patrons' box in town %s: a press by %s could not be decided", townId, taker.name());
            return Outcome.refused("error: " + error);
        });
    }

    /** Home thread, step 1. The coins to hand over (reserved), or null when the press was answered with a line. */
    @Nullable
    private static int[] decide(World home, UUID townId, MuseumDonations.Donor taker, String key) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        if (town == null) {
            taker.tell(Message.translation(L + "noTown"));
            return null;
        }
        if (!town.hasMemberOrOwner(taker.uuid())) {
            taker.tell(Message.translation(L + "membersOnly"));
            return null;
        }
        Box box = readNow(home, townId);
        if (box == null) {
            taker.tell(Message.translation(L + "noTown"));
            return null;
        }
        if (box.coins() <= 0) {
            taker.tell(box.daily() > 0
                ? Message.translation(L + "empty").param("daily", Integer.toString(box.daily()))
                : Message.translation(L + "emptyNoPatrons"));
            return null;
        }
        if (!MuseumDonations.reserve(key)) {
            taker.tell(Message.translation(L + "busy"));
            return null;
        }
        return new int[] {box.coins()};
    }

    /** Interior thread, step 2. How many of the coins are now in the taker's pack (its file written when any are). */
    private static int giveNow(MuseumDonations.Donor taker, int coins) {
        if (!taker.present() || coins <= 0) {
            return 0;
        }
        List<ItemStack> left = taker.giveFitting(List.of(new ItemStack(GoldCoinPayment.coinItemId(), coins)));
        int notGiven = 0;
        for (ItemStack stack : left) {
            notGiven += stack == null ? 0 : stack.getQuantity();
        }
        int inPack = Math.max(0, coins - notGiven);
        if (inPack > 0) {
            // D6: the inventory changed; the file first, the record after.
            taker.saveNow();
        }
        return inPack;
    }

    /** Home thread, step 3. */
    private static Box record(World home, UUID townId, MuseumDonations.Donor taker, int coins, int inPack) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        if (town == null) {
            throw new IllegalStateException("the town is gone");
        }
        TownMuseum museum = town.getMuseum();
        // Subtract exactly what was reserved: coins the patrons added meanwhile stay in the box.
        museum.setPatronsCoins(museum.patronsCoins() - coins);
        int owed = coins - inPack;
        if (owed > 0) {
            String text = MuseumStacks.encode(new ItemStack(GoldCoinPayment.coinItemId(), owed));
            if (text == null) {
                museum.setPatronsCoins(museum.patronsCoins() + owed);
            } else {
                museum.owe(taker.uuid().toString(), text);
            }
        }
        MuseumSaves.townNow(tm, town);
        // The kill tests time their hard stop from this line.
        LOG.atInfo().log("Museum patrons' box collected: %s took %s coins in town %s (%s in the pack, player file asked first; %s owed)",
            taker.name(), coins, townId, inPack, owed);
        long today = VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore());
        return boxOf(museum, today);
    }

    /** Interior thread, step 4. */
    private static Outcome finish(World interior, MuseumDonations.Donor taker, Box box, int coins, int inPack, String key) {
        try {
            show(interior, box.state());
            int[] at = cell();
            if (at != null && inPack > 0) {
                Store<EntityStore> store = interior.getEntityStore().getStore();
                MuseumPatronsBoxTuning tuning = MuseumPatronsBoxTuning.current();
                try {
                    ParticleUtil.spawnParticleEffect(tuning.collectParticle(), new Vector3d(at[0] + 0.5, at[1] + 0.9, at[2] + 0.5), store);
                } catch (RuntimeException noParticle) {
                    LOG.atFine().log("Museum patrons' box: particle %s not shown (%s)", tuning.collectParticle(), noParticle);
                }
                int sound = SoundEvent.getAssetMap().getIndex(tuning.collectSound());
                if (sound == Integer.MIN_VALUE || sound == SoundEvent.EMPTY_ID) {
                    sound = SoundEvent.getAssetMap().getIndex(com.hexvane.aetherhaven.AetherhavenConstants.EVENT_TITLE_SHORT_SUCCESS_SOUND_ID);
                }
                if (sound != Integer.MIN_VALUE && sound != SoundEvent.EMPTY_ID) {
                    SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, at[0] + 0.5, at[1] + 0.8, at[2] + 0.5, 1.0f, 1.0f, store);
                }
            }
            if (inPack > 0) {
                taker.tell(Message.translation(L + "collected").param("coins", Integer.toString(inPack)).param("daily", Integer.toString(box.daily())));
            }
            if (coins > inPack) {
                taker.tell(Message.translation(L + "owed").param("coins", Integer.toString(coins - inPack)));
            }
            return new Outcome(coins, coins - inPack, null);
        } finally {
            MuseumDonations.release(key);
        }
    }

    // ------------------------------------------------------------------------------------------------ hooks

    /** The awake-only room task: the box shows its state after each wake and is brought up to date every ten seconds. */
    static final class Keeper implements MuseumRoomTask.Listener {
        @Override
        public void awake(@Nonnull World interior, @Nonnull UUID townId) {
            TICKS.put(townId, 0);
            refresh(interior, townId).exceptionally(error -> null);
        }

        @Override
        public void tick(@Nonnull World interior, @Nonnull UUID townId) {
            int n = TICKS.merge(townId, 1, Integer::sum);
            if (n % REFRESH_EVERY_TICKS == 0) {
                refresh(interior, townId).exceptionally(error -> null);
            }
        }

        @Override
        public void asleep(@Nonnull UUID townId) {
            TICKS.remove(townId);
        }
    }

    /**
     * Each home world's dawn: every town of that world with a Museum is brought up to date, at that day's rate, whether
     * its galleries are loaded or anybody is online. A box whose galleries are awake shows the change at once.
     */
    static final class Dawn implements GameTimeTickListener {
        private final Map<String, Long> lastDay = new ConcurrentHashMap<>();

        @Override
        public void onSmoothGameMinuteAdvanced(
            @Nonnull Store<EntityStore> store, @Nonnull World world, @Nonnull WorldTimeResource wtr, long prevEpochMinute, long newEpochMinute
        ) {
            if (MuseumInteriorService.isInterior(world) || !MuseumService.available()) {
                return;
            }
            // Only worlds that keep towns (never an instance) get a town manager.
            if (!com.hexvane.aetherhaven.world.PersistentWorldSupport.shouldPersistWorldData(world)
                || store.getResource(WorldTimeResource.getResourceType()) == null) {
                return;
            }
            long today = VillagerReputationService.currentGameEpochDay(store);
            Long before = lastDay.put(world.getName(), today);
            if (before != null && before == today) {
                return;
            }
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (plugin == null) {
                return;
            }
            // The town record is changed on the world's own thread, as every other daily pass does.
            world.execute(() -> {
                try {
                    TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                    int towns = 0;
                    for (TownRecord town : new ArrayList<>(tm.allTowns())) {
                        if (world.getName().equals(town.getWorldName()) && MuseumService.hasMuseum(plugin, town)) {
                            dawnTown(tm, town, today);
                            towns++;
                        }
                    }
                    LOG.atInfo().log("Museum patrons' box: dawn of day %s in %s, %s town(s) with a Museum brought up to date", today, world.getName(), towns);
                } catch (RuntimeException e) {
                    LOG.atWarning().withCause(e).log("Museum patrons' box: the dawn pass of %s failed", world.getName());
                }
            });
        }
    }

    /**
     * HOME thread. One town's dawn: the box brought up to {@code today} and, when its galleries are awake, the box block
     * shows the new state. Returns the box after it. Package-private for the check.
     */
    @Nonnull
    static Box dawnTown(@Nonnull TownManager tm, @Nonnull TownRecord town, long today) {
        MuseumWanted.noteHomeDay(town.getTownId(), today);
        if (accrueTo(town.getMuseum(), today)) {
            tm.markDirty(town);
        }
        Box box = boxOf(town.getMuseum(), today);
        World interior = MuseumInteriorService.loadedInterior(town.getTownId());
        if (interior != null && interior.isAlive()) {
            try {
                interior.execute(() -> show(interior, box.state()));
            } catch (RuntimeException closed) {
                // The galleries are closing; the next wake shows the box.
            }
        }
        return box;
    }

    /** Use on the box: collect what the patrons left, or hear when they come. */
    public static final class Use extends SimpleBlockInteraction {
        @Nonnull
        public static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC)
            .documentation("Museum Patrons' Box: collect the gold coins the patrons left.")
            .build();

        @Override
        protected void interactWithBlock(
            @Nonnull World world, @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull InteractionType type, @Nonnull InteractionContext context,
            @Nullable ItemStack itemInHand, @Nonnull ChunkGrid chunkGrid, @Nonnull org.joml.Vector3i targetBlock, @Nonnull CooldownHandler cooldownHandler
        ) {
            if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.MUSEUM)) {
                return;
            }
            Ref<EntityStore> player = context.getEntity();
            if (type != InteractionType.Use || player == null) {
                context.getState().state = InteractionState.Failed;
                return;
            }
            // Never inside the interaction's own tick: the pack and the record change in tasks afterwards.
            world.execute(() -> {
                if (!player.isValid()) {
                    return;
                }
                PlayerRef playerRef = player.getStore().getComponent(player, PlayerRef.getComponentType());
                UUID townId = MuseumInteriorService.townIdOf(world);
                if (playerRef == null) {
                    return;
                }
                if (townId == null || !MuseumInteriorService.isInterior(world)) {
                    playerRef.sendMessage(Message.translation(L + "noTown"));
                    return;
                }
                collect(world, new MuseumDonations.PlayerDonor(player, playerRef), townId)
                    .orTimeout(20, TimeUnit.SECONDS)
                    .exceptionally(error -> {
                        LOG.atWarning().withCause(error).log("Museum patrons' box: a press by %s failed", playerRef.getUsername());
                        return null;
                    });
            });
        }

        @Override
        protected void simulateInteractWithBlock(
            @Nonnull InteractionType interactionType, @Nonnull InteractionContext interactionContext, @Nullable ItemStack itemStack,
            @Nonnull World world, @Nonnull ChunkGrid chunkGrid, @Nonnull org.joml.Vector3i vector3i
        ) {}
    }
}
