package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Take-back (DESIGN 5.4): a member takes a piece back from its Placard and gets the stored stack, exactly.
 * OWNER: m2-extras (Wave 3). Callers: m2-screens (MuseumPlacardPage asks {@link #possible} per seat and calls
 * {@link #takeBack} on the button); the check {@code /ah test museumtakeback} drives {@link #run} with packs.
 *
 * <p>Three steps, each on the thread of the world it touches, like a placing:
 * <ol>
 * <li>home: the taker is a member, the galleries are not stale, the {@code townId:wing:itemId} reservation is free
 *     (the same set a placing takes, so a placing and a take-back of one piece never cross); the stored stack reads on
 *     this server; the record is removed and saved; a snapshot is taken. The reservation is HELD;</li>
 * <li>interior: the seat's sections are woken, the stack goes into the taker's pack (or is owed in the town record,
 *     handed over at the Door, when the pack is full or the taker has left), the seat is reconciled with the snapshot
 *     (each way removes its own thing: item, posed model, block, stage block, figure piece, creature, still), and the
 *     glint of that seat is forgotten;</li>
 * <li>the reservation is released, on every path.</li>
 * </ol>
 * Nothing sticky moves: paid steps, paid sets, a completed wing, stages, the fossil and the pocket Ledger mark stay.
 * The Wanted bonus of the piece is marked spent (so taking pieces back cannot steer the Wanted line to farm it).
 */
public final class MuseumTakeBack {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final String L = "aetherhaven_museum_extras.";

    private MuseumTakeBack() {}

    /** What one take-back did. {@code stack} is the stack handed out (null when nothing was). */
    record Outcome(boolean ok, boolean owed, @Nullable ItemStack stack, @Nonnull String detail) {
        static Outcome refused(@Nonnull String detail) {
            return new Outcome(false, false, null, detail);
        }
    }

    /** Whether this piece can be taken back at all: a record with a stack that deserialises on this server. */
    public static boolean possible(@Nullable TownMuseum museum, @Nonnull String wingId, @Nonnull String itemId) {
        if (museum == null) {
            return false;
        }
        TownMuseum.Donation donation = museum.donation(wingId, itemId);
        if (donation == null || donation.stack() == null) {
            return false;
        }
        try {
            ItemStack stack = MuseumStacks.decode(donation.stack());
            // m2-play-code: the Curator's copy of a read note stays in the Reading Room; there is nothing to give back.
            return stack != null && !MuseumStacks.isCuratorCopy(stack);
        } catch (RuntimeException unreadable) {
            return false;
        }
    }

    /**
     * Interior world thread. Removes the record under the {@code townId:wing:itemId} reservation, hands the stored
     * stack to the player and reconciles the mount. Lamps, seals, banners, paid steps, paid sets, the fossil and the
     * Wanted bonus do not move. Completes with false (and changes nothing) when it is not possible or the player is
     * not a member.
     */
    @Nonnull
    public static CompletableFuture<Boolean> takeBack(
        @Nonnull World interior, @Nonnull Ref<EntityStore> player, @Nonnull UUID townId, @Nonnull String wingId, @Nonnull String itemId
    ) {
        if (!player.isValid()) {
            return CompletableFuture.completedFuture(false);
        }
        PlayerRef playerRef = player.getStore().getComponent(player, PlayerRef.getComponentType());
        if (playerRef == null) {
            return CompletableFuture.completedFuture(false);
        }
        MuseumDonations.Donor taker = new MuseumDonations.PlayerDonor(player, playerRef);
        // The page waits on this; it must always answer. A late answer still finishes the work (and the reservation is
        // released by the work itself), the page only shows the failure line.
        return run(interior, taker, townId, wingId, itemId)
            .thenApply(Outcome::ok)
            .completeOnTimeout(false, 20, TimeUnit.SECONDS)
            .exceptionally(error -> false);
    }

    /** Any thread. The take-back for any taker (a player, or a pack in the check). */
    @Nonnull
    static CompletableFuture<Outcome> run(
        @Nonnull World interior, @Nonnull MuseumDonations.Donor taker, @Nonnull UUID townId, @Nonnull String wingId, @Nonnull String itemId
    ) {
        World home = MuseumInteriorService.homeOf(townId);
        if (home == null || !townId.equals(MuseumInteriorService.townIdOf(interior))) {
            taker.tell(Message.translation(L + "takeBack.noTown"));
            return CompletableFuture.completedFuture(Outcome.refused("no loaded town owns these galleries"));
        }
        MuseumInteriorLifecycle.touch(townId);
        String key = MuseumSeat.reservationKey(townId, wingId, itemId);
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        CompletableFuture<Removed> removed;
        try {
            removed = CompletableFuture.supplyAsync(() -> remove(home, townId, taker, plan, key, wingId, itemId), home);
        } catch (RuntimeException refused) {
            taker.tell(Message.translation(L + "takeBack.noTown"));
            return CompletableFuture.completedFuture(Outcome.refused("the town's world takes no work: " + refused));
        }
        return removed.thenCompose(done -> {
            if (done.refusal() != null) {
                return CompletableFuture.completedFuture(done.refusal());
            }
            // m2-fix-give (D6, saves 1): the record still holds the piece and the reservation is held. The stack goes
            // into the pack and the taker's file is written FIRST; only then is the record removed and saved. A hard stop
            // between the two can at worst leave the piece both on show and in the pack for one tick, never in neither.
            MuseumSeat seat = plan.seatFor(wingId, itemId);
            List<int[]> cells = new ArrayList<>();
            if (seat != null) {
                cells.add(new int[] {(int) Math.floor(seat.x()), (int) Math.floor(seat.y()), (int) Math.floor(seat.z())});
                MuseumMount mount = seat.mountId() == null ? null : plan.mount(seat.roomId(), seat.mountId());
                if (mount != null) {
                    cells.addAll(mount.cells());
                }
            }
            CompletableFuture<Void> awake = cells.isEmpty() ? CompletableFuture.completedFuture(null)
                : MuseumDisplayService.wake(interior, cells).completeOnTimeout(null, 5, TimeUnit.SECONDS).exceptionally(error -> null);
            // Step 2, interior: the stack into the pack and the taker's file written now (or nothing, when it cannot go).
            return awake.thenCompose(ignored -> {
                CompletableFuture<Boolean> given;
                try {
                    given = CompletableFuture.supplyAsync(() -> giveNow(interior, taker, seat, done), interior);
                } catch (RuntimeException refused) {
                    // The galleries closed meanwhile: nothing was handed out, so the record owes it (step 3).
                    given = CompletableFuture.completedFuture(false);
                }
                return given.exceptionally(error -> {
                    LOG.atWarning().withCause(error).log("Museum take-back of %s: the hand-over failed before the stack reached the pack", done.key());
                    return false;
                });
            }).thenCompose(inPack -> {
                // Step 3, home: the record goes (owing the stack in the same change when it did not reach the pack) and
                // is saved after the taker's file.
                CompletableFuture<Removed> removedNow;
                try {
                    removedNow = CompletableFuture.supplyAsync(() -> removeRecord(home, townId, taker, done, wingId, itemId, inPack), home);
                } catch (RuntimeException refused) {
                    removedNow = CompletableFuture.failedFuture(refused);
                }
                return removedNow.thenCompose(after -> {
                    // Step 4, interior: the seat's own way takes its thing down; the glint is forgotten; the key is released.
                    try {
                        return CompletableFuture.supplyAsync(() -> takeDown(interior, townId, taker, plan, seat, after, inPack), interior);
                    } catch (RuntimeException refused) {
                        MuseumDonations.release(key);
                        return CompletableFuture.completedFuture(new Outcome(true, !inPack, done.stack(), "taken back; the galleries closed before the display was taken down"));
                    }
                }).exceptionally(error -> {
                    MuseumDonations.release(key);
                    if (inPack) {
                        // The town's world refused the removal after the stack reached the pack: the piece is both in the
                        // pack and still in the record. Rare (the world stopping); written down loudly.
                        LOG.atSevere().withCause(error).log("Museum take-back of %s in town %s: the stack is in the pack but the record could not be changed", done.key(), townId);
                        return new Outcome(true, false, done.stack(), "in the pack; the record could not be changed");
                    }
                    LOG.atWarning().withCause(error).log("Museum take-back of %s in town %s: nothing changed (the record keeps the piece)", done.key(), townId);
                    taker.tell(Message.translation(L + "takeBack.noTown"));
                    return Outcome.refused("the record could not be changed; nothing moved");
                });
            });
        }).exceptionally(error -> {
            LOG.atWarning().withCause(error).log("Museum take-back of %s:%s in town %s could not be decided", wingId, itemId, townId);
            return Outcome.refused("error: " + error);
        });
    }

    /** What the home step did: a refusal, or the stack and the snapshot to show from. */
    private record Removed(@Nullable Outcome refusal, @Nullable ItemStack stack, @Nullable TownMuseum snapshot, @Nonnull String key) {}

    /**
     * Home thread, step 1. Rules 8 (m2-fix-give): whatever key the client sent, the taker must be a member of THIS town,
     * the record must still hold THIS exhibit with a stack this server reads, and no reservation may be open on it. The
     * record is NOT changed here; the reservation is held from here to the end.
     */
    private static Removed remove(
        World home, UUID townId, MuseumDonations.Donor taker, MuseumPlanGenerator.Plan plan, String key, String wingId, String itemId
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        if (town == null) {
            taker.tell(Message.translation(L + "takeBack.noTown"));
            return new Removed(Outcome.refused("the town is gone"), null, null, key);
        }
        if (!town.hasMemberOrOwner(taker.uuid())) {
            taker.tell(Message.translation(L + "takeBack.membersOnly"));
            return new Removed(Outcome.refused("not a member"), null, null, key);
        }
        TownMuseum museum = town.getMuseum();
        if (!plan.isEmpty() && MuseumInteriorService.stale(museum)) {
            taker.tell(Message.translation("aetherhaven_museum_glue.rearranged"));
            return new Removed(Outcome.refused("the galleries were built from another plan"), null, null, key);
        }
        if (!plan.isEmpty() && plan.seatFor(wingId, itemId) == null && museum.donation(wingId, itemId) == null) {
            taker.tell(Message.translation(L + "takeBack.gone"));
            return new Removed(Outcome.refused("no such exhibit"), null, null, key);
        }
        if (!MuseumDonations.reserve(key)) {
            taker.tell(Message.translation(L + "takeBack.busy"));
            return new Removed(Outcome.refused("someone is placing or taking back this piece right now"), null, null, key);
        }
        try {
            TownMuseum.Donation donation = museum.donation(wingId, itemId);
            if (donation == null) {
                MuseumDonations.release(key);
                taker.tell(Message.translation(L + "takeBack.gone"));
                return new Removed(Outcome.refused("not on show"), null, null, key);
            }
            ItemStack stack = MuseumStacks.decode(donation.stack());
            if (stack == null) {
                MuseumDonations.release(key);
                taker.tell(Message.translation(L + "takeBack.forGood"));
                return new Removed(Outcome.refused("given for good: no stack this server can read"), null, null, key);
            }
            if (MuseumStacks.isCuratorCopy(stack)) {
                // m2-play-code: a note lodged from a member's reading is the Curator's copy; it is not theirs to take.
                MuseumDonations.release(key);
                taker.tell(Message.translation(L + "takeBack.copied"));
                return new Removed(Outcome.refused("the Curator's copy of a read note: take-back does not apply"), null, null, key);
            }
            return new Removed(null, stack, null, key);
        } catch (RuntimeException e) {
            MuseumDonations.release(key);
            throw e;
        }
    }

    /** Interior thread, step 2. True when the stack is now in the taker's pack and their file was written. */
    private static boolean giveNow(World interior, MuseumDonations.Donor taker, @Nullable MuseumSeat seat, Removed done) {
        ItemStack stack = done.stack();
        if (!taker.present() || !taker.fits(List.of(stack))) {
            return false;
        }
        List<ItemStack> left = taker.giveFitting(List.of(stack));
        if (!left.isEmpty()) {
            return false;
        }
        // D6: the inventory changed; the file first, the record after.
        taker.saveNow();
        return true;
    }

    /**
     * Home thread, step 3. The record goes; the stack is owed in the same change when it did not reach the pack; the
     * piece's Wanted bonus is marked spent; the record is saved (after the taker's file, MuseumSaves).
     */
    private static Removed removeRecord(
        World home, UUID townId, MuseumDonations.Donor taker, Removed done, String wingId, String itemId, boolean inPack
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        if (town == null) {
            throw new IllegalStateException("the town is gone");
        }
        TownMuseum museum = town.getMuseum();
        TownMuseum.Donation donation = museum.donation(wingId, itemId);
        if (donation == null) {
            // Cannot happen under the reservation; never owe a piece that is no longer in the record.
            LOG.atSevere().log("Museum take-back of %s in town %s: the record lost the piece under the reservation", done.key(), townId);
            return new Removed(null, done.stack(), museum.snapshot(), done.key());
        }
        museum.wing(wingId).donated().remove(itemId);
        if (!inPack) {
            String text = MuseumStacks.encode(done.stack());
            if (text != null) {
                museum.owe(taker.uuid().toString(), text);
            } else {
                // Nothing to owe it as: the piece stays on show.
                museum.wing(wingId).donated().put(itemId, donation);
                throw new IllegalStateException("the stack cannot be written down to be owed");
            }
        }
        // Decision (written in the notes): a piece taken back can never be the Wanted piece again, so taking pieces back
        // cannot steer the week's pick onto one the player already holds.
        museum.markWantedPaid(wingId + ":" + itemId);
        MuseumSaves.townNow(tm, town);
        // The kill tests time their hard stop from this line.
        LOG.atInfo().log("Museum take-back recorded: %s took back %s in town %s (%s)", taker.name(), done.key(), townId,
            inPack ? "in the pack, player file asked first" : "owed in the record");
        return new Removed(null, done.stack(), museum.snapshot(), done.key());
    }

    /** Interior thread, step 4. The seat reconciled, the glint forgotten, the taker told; the reservation released. */
    private static Outcome takeDown(
        World interior, UUID townId, MuseumDonations.Donor taker, MuseumPlanGenerator.Plan plan, @Nullable MuseumSeat seat, Removed done, boolean inPack
    ) {
        ItemStack stack = done.stack();
        try {
            try {
                Message item = Message.translation(MuseumDonations.itemNameKey(stack.getItemId()));
                taker.tell(Message.translation(L + (inPack ? "takeBack.done" : "takeBack.owed")).param("item", item));
            } catch (RuntimeException e) {
                LOG.atWarning().withCause(e).log("Museum take-back of %s: the line to the taker failed", done.key());
            }
            if (seat != null && done.snapshot() != null) {
                try {
                    MuseumShows.reconcile(new com.hexvane.aetherhaven.museum.show.MuseumShow.Context(
                        townId, interior, plan, done.snapshot(), done.snapshot().builtInteriorBounds(), seat));
                } catch (RuntimeException e) {
                    // The record no longer holds it; the next wake's reconcile takes it down.
                    LOG.atWarning().withCause(e).log("Museum: %s was taken back but its display could not be removed now", seat.key());
                }
                MuseumGlint.forget(townId, seat.key());
            }
            return new Outcome(true, !inPack, stack, inPack ? "taken back into the pack" : "taken back and owed");
        } finally {
            MuseumDonations.release(done.key());
        }
    }

    /** Called once from MuseumBootstrap.register: the check {@code /ah test museumtakeback}. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        AetherhavenTestCommand.addFeatureCheck(new Check());
        AetherhavenTestCommand.addFeatureCheck(new CheckAfter());
    }

    // ------------------------------------------------------------------------------------------------ the check

    /** Events of the museum, counted per town and type since the server started, for the check. */
    private static final java.util.Map<String, java.util.concurrent.atomic.AtomicInteger> EVENTS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicBoolean LISTENING = new java.util.concurrent.atomic.AtomicBoolean();
    static final String PREFIX = "Museum take-back check: ";
    static final String AFTER_PREFIX = "Museum take-back restart check: ";

    private static void listen() {
        if (LISTENING.compareAndSet(false, true)) {
            com.hexvane.aetherhaven.plugin.CuriosityEvents.subscribe(com.hexvane.aetherhaven.plugin.CuriosityEvents.ANY, event -> {
                if (event.townId() != null && event.type().startsWith("museum.")) {
                    EVENTS.computeIfAbsent(event.townId() + "|" + event.type(), k -> new java.util.concurrent.atomic.AtomicInteger()).incrementAndGet();
                }
            });
        }
    }

    private static int events(UUID townId, String type) {
        var count = EVENTS.get(townId + "|" + type);
        return count == null ? 0 : count.get();
    }

    private static String eventLine(UUID townId) {
        return "donated " + events(townId, "museum.donated") + ", set completed " + events(townId, "museum.setCompleted") + ", wing completed "
            + events(townId, "museum.wingCompleted") + ", count step " + events(townId, "museum.countStep");
    }

    /** The part of the events that must never rise again on a placing after a take-back. */
    private static String paidEvents(UUID townId) {
        return events(townId, "museum.setCompleted") + "/" + events(townId, "museum.wingCompleted") + "/" + events(townId, "museum.countStep");
    }

    private static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }

    private static Throwable root(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static java.nio.file.Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-takeback-fixture.txt");
    }

    /** What the record holds that must never move back: everything but the donations and the owed stacks, as JSON. */
    private record Sticky(String json, int records, int owed, boolean wantedPaid) {}

    private static CompletableFuture<Sticky> sticky(World home, UUID townId, UUID owner, String wantedKey) {
        return CompletableFuture.supplyAsync(() -> {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
            require(town != null, "record", "the fixture town is gone");
            TownMuseum museum = town.getMuseum();
            TownMuseum copy = museum.snapshot();
            int records = 0;
            for (TownMuseum.WingState state : copy.wings().values()) {
                if (state != null) {
                    records += state.donated().size();
                    state.donated().clear();
                }
            }
            int owed = copy.takeOwed(owner.toString()).size();
            return new Sticky(new com.google.gson.Gson().toJson(copy), records, owed, museum.wantedPaid(wantedKey));
        }, home);
    }

    private static int[] useCell(MuseumPlanGenerator.Plan plan, MuseumSeat seat) {
        if (seat.mountId() != null) {
            MuseumMount mount = plan.mount(seat.roomId(), seat.mountId());
            return mount == null ? null : new int[] {mount.x(), mount.y(), mount.z()};
        }
        MuseumHabitat habitat = seat.habitatId() == null ? null : plan.habitat(seat.roomId(), seat.habitatId());
        return habitat == null || habitat.use() == null ? null : new int[] {habitat.use().x(), habitat.use().y(), habitat.use().z()};
    }

    private static String blockAt(World world, int[] cell) {
        var type = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(world, cell[0], cell[1], cell[2]);
        return type == null ? "(not in memory)" : type.getId();
    }

    private static CompletableFuture<String> blockAtLater(World world, int[] cell) {
        return CompletableFuture.supplyAsync(() -> blockAt(world, cell), world);
    }

    private static CompletableFuture<MuseumDonations.Result> place(World interior, MuseumDonations.PackDonor donor, String itemId, int[] cell) {
        donor.hold(itemId);
        return CompletableFuture.supplyAsync(() -> MuseumDonations.useDisplay(interior, donor, cell[0], cell[1], cell[2]), interior)
            .thenCompose(future -> future);
    }

    private static CompletableFuture<Outcome> take(World interior, MuseumDonations.Donor donor, UUID townId, MuseumSeat seat) {
        return CompletableFuture.supplyAsync(() -> run(interior, donor, townId, seat.wingId(), seat.itemId()), interior).thenCompose(future -> future);
    }

    private static CompletableFuture<Void> pause(long millis) {
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS));
    }

    /** The census, read again for up to six seconds while it is wrong; fails unless it is right with {@code expected} records. */
    private static CompletableFuture<String> count(World home, World interior, UUID townId, int expected, String when, long deadline) {
        return MuseumInteriorService.census(home, interior, townId).thenCompose(census -> stageMounts(home, interior, townId).thenCompose(mounts -> {
            // The census compares the stage way exhibit for fixture; a Series Shelf shows up to six notes as ONE
            // fixture in a changed state (REQUEST in the notes). Here the stage way is right when at least every mount
            // holding a stage exhibit is in a changed state; every other way is compared as the census does.
            List<String> wrong = new ArrayList<>();
            for (String line : census.wrong()) {
                if (!(line.startsWith("stage shows ") && census.shown().getOrDefault(MuseumShows.STAGE, 0) >= mounts)) {
                    wrong.add(line);
                }
            }
            boolean right = census.records() == expected && census.seated() == expected && wrong.isEmpty();
            if (!right && System.currentTimeMillis() < deadline) {
                return pause(300).thenCompose(ignored -> count(home, interior, townId, expected, when, deadline));
            }
            require(right, "count " + when, "expected " + expected + " exhibits: " + census.line() + " (" + mounts + " mounts hold a stage exhibit)");
            return CompletableFuture.completedFuture(census.line() + (census.wrong().isEmpty() ? "" : " (the census's stage rule; " + mounts + " mounts hold a stage exhibit, all in a changed state)"));
        }));
    }

    /** How many mounts hold at least one exhibit shown by the stage way, by the record as it stands. */
    private static CompletableFuture<Integer> stageMounts(World home, World interior, UUID townId) {
        return MuseumInteriorService.checkContext(home, interior, townId).thenApplyAsync(context -> {
            java.util.Set<String> mounts = new java.util.HashSet<>();
            for (MuseumSeat seat : context.plan().seats()) {
                if (seat.mountId() != null && context.shown(seat) && MuseumShows.STAGE.equals(MuseumDisplayService.wayOf(context, seat))) {
                    mounts.add(seat.roomId() + "/" + seat.mountId());
                }
            }
            return mounts.size();
        }, interior);
    }

    private static CompletableFuture<String> count(World home, World interior, UUID townId, int expected, String when) {
        return count(home, interior, townId, expected, when, System.currentTimeMillis() + 6000);
    }

    /** A full reconcile of the museum after the act must find nothing to do. */
    private static CompletableFuture<Void> settledWorld(World home, World interior, UUID townId, String when) {
        return MuseumInteriorService.reconcile(home, interior, townId).thenAccept(result ->
            require(result.spawned() == 0 && result.removed() == 0, "reconcile " + when, "a full reconcile after it still did " + result));
    }

    /** The encoded stack of the one stack of this item in the pack, or null. */
    @Nullable
    private static String packStack(com.hypixel.hytale.server.core.inventory.container.ItemContainer pack, String itemId) {
        for (short slot = 0; slot < pack.getCapacity(); slot++) {
            ItemStack stack = pack.getItemStack(slot);
            if (!ItemStack.isEmpty(stack) && itemId.equals(stack.getItemId())) {
                return MuseumStacks.encode(stack);
            }
        }
        return null;
    }

    private static int coins(com.hypixel.hytale.server.core.inventory.container.ItemContainer pack) {
        return com.hexvane.aetherhaven.inventory.InventoryMaterials.count(pack, com.hexvane.aetherhaven.economy.GoldCoinPayment.coinItemId());
    }

    /**
     * {@code /ah test museumtakeback} (console): place, take back, place again on the REAL museum, with everything a
     * placing pays read after each act; every way of showing taken back; two members at once; a stranger; a record
     * given for good; a full pack. The town is left for {@code museumtakebackafter} after a restart.
     */
    static final class Check extends com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand {
        Check() {
            super("museumtakeback", "Museum take-back: place, take back, place again; nothing paid twice");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(com.hypixel.hytale.server.core.command.system.CommandContext ctx) {
            java.util.function.Consumer<String> report = said -> {
                String text = MuseumInteriorService.checkLine(said);
                ctx.sendMessage(Message.raw(text));
                LOG.atInfo().log(text);
            };
            if (ctx.isPlayer()) {
                report.accept(PREFIX + "FAIL at setup: run it from the server console.");
                return CompletableFuture.completedFuture(null);
            }
            List<String> facts = new ArrayList<>();
            return headless(facts).orTimeout(170, TimeUnit.SECONDS).handle((done, error) -> {
                report.accept(error == null ? PREFIX + "PASS. " + String.join(" ", facts)
                    : PREFIX + "FAIL at " + root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }
    }

    /**
     * A pack donor whose hand-over ({@code giveFitting}) or whose file save ({@code saveNow}) throws ONCE: drives the
     * error paths of a take-back and of a placing (m2-fix-give, rules 7; the m2-extras review's open point).
     */
    private static final class Failing implements MuseumDonations.Donor {
        private final MuseumDonations.PackDonor inner;
        final java.util.concurrent.atomic.AtomicBoolean failGive = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.concurrent.atomic.AtomicBoolean failSave = new java.util.concurrent.atomic.AtomicBoolean();

        Failing(MuseumDonations.PackDonor inner) {
            this.inner = inner;
        }

        @Nonnull @Override public UUID uuid() { return inner.uuid(); }
        @Nonnull @Override public String name() { return inner.name(); }
        @Override public boolean present() { return inner.present(); }
        @Override public int count(@Nonnull String itemId) { return inner.count(itemId); }
        @Override public boolean takeOne(@Nonnull String itemId) { return inner.takeOne(itemId); }
        @Override public int held(@Nonnull String itemId) { return inner.held(itemId); }
        @Override public boolean takeHeld(@Nonnull String itemId) { return inner.takeHeld(itemId); }
        @Nullable @Override public String heldItemId() { return inner.heldItemId(); }
        @Nullable @Override public ItemStack takeHeldStack(@Nonnull String itemId) { return inner.takeHeldStack(itemId); }
        @Nullable @Override public ItemStack takeOneStack(@Nonnull String itemId) { return inner.takeOneStack(itemId); }
        @Override public boolean fits(@Nonnull List<ItemStack> stacks) { return inner.fits(stacks); }
        @Override public void give(@Nonnull List<ItemStack> stacks, @Nonnull World room, @Nonnull Vector3d fallback) { inner.give(stacks, room, fallback); }
        @Override public void tell(@Nonnull Message message) { inner.tell(message); }

        @Nonnull
        @Override
        public List<ItemStack> giveFitting(@Nonnull List<ItemStack> stacks) {
            if (failGive.getAndSet(false)) {
                throw new IllegalStateException("injected by the check: the hand-over failed");
            }
            return inner.giveFitting(stacks);
        }

        @Override
        public void saveNow() {
            if (failSave.getAndSet(false)) {
                throw new IllegalStateException("injected by the check: the file save failed after the take");
            }
        }
    }

    /** Home thread read: how many stacks are owed to the player, and takes them back out (decoded) when asked. */
    private static CompletableFuture<List<ItemStack>> takeOwedBack(World home, UUID townId, UUID player) {
        return CompletableFuture.supplyAsync(() -> {
            TownRecord record = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
            require(record != null, "error paths", "the fixture town is gone");
            List<ItemStack> out = new ArrayList<>();
            for (String text : record.getMuseum().takeOwed(player.toString())) {
                ItemStack stack = MuseumStacks.decode(text);
                require(stack != null, "error paths", "an owed stack does not read: " + text);
                out.add(stack);
            }
            return out;
        }, home);
    }

    /**
     * 6b. (a) A take-back whose hand-over throws: the piece leaves the record and is owed (never in neither place,
     * never in both), the key is released (a placing right after works). (b) A placing whose file save throws after
     * the stack left the hand: nothing is recorded and the stack is owed. Each owed stack is taken back out of the
     * record and placed again, so the fixture ends as it was.
     */
    private static CompletableFuture<Void> failurePaths(
        World home, World interior, UUID townId, UUID owner, MuseumDonations.PackDonor member,
        com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer pack, MuseumSeat seat, MuseumPlanGenerator.Plan plan, List<String> facts
    ) {
        String itemId = seat.itemId();
        int[] cell = useCell(plan, seat);
        Failing failing = new Failing(member);
        failing.failGive.set(true);
        int before = member.count(itemId);
        return take(interior, failing, townId, seat).thenCompose(outcome -> {
            require(outcome.ok() && outcome.owed(), "error paths (a)", "a take-back whose hand-over threw answered " + outcome.ok() + "/" + outcome.owed() + " " + outcome.detail());
            require(member.count(itemId) == before, "error paths (a)", "the pack holds " + member.count(itemId) + " of " + itemId + " (was " + before + ")");
            return pause(500).thenCompose(ignored -> MuseumInteriorService.shownKeys(home, townId)).thenCompose(shown -> {
                require(!shown.contains(seat.key()), "error paths (a)", seat.key() + " is still in the record after the take-back");
                return takeOwedBack(home, townId, owner);
            });
        }).thenCompose(owed -> {
            require(owed.size() == 1 && itemId.equals(owed.getFirst().getItemId()), "error paths (a)", "owed after the failed hand-over: " + owed);
            pack.addItemStack(owed.getFirst());
            return place(interior, member, itemId, cell);
        }).thenCompose(again -> {
            require(again.kind() == MuseumDonations.Kind.DONATED, "error paths (a)", "placing after the failed take-back: " + again.kind() + " " + again.detail() + " (the key was not released?)");
            facts.add("6b. ERROR PATHS: a take-back of " + seat.key() + " whose hand-over threw left the record and was owed (1 stack, in neither the pack twice nor the record), and a placing right after took the key.");
            // (b) the placing whose save throws after the take: take it back first, normally.
            return take(interior, member, townId, seat);
        }).thenCompose(back -> {
            require(back.ok() && !back.owed() && member.count(itemId) == before + 1, "error paths (b)", "the normal take-back before (b): " + back.detail());
            Failing saving = new Failing(member);
            saving.failSave.set(true);
            member.hold(itemId);
            return CompletableFuture.supplyAsync(() -> MuseumDonations.useDisplay(interior, saving, cell[0], cell[1], cell[2]), interior).thenCompose(f -> f);
        }).thenCompose(failed -> {
            require(failed.kind() == MuseumDonations.Kind.REFUSED, "error paths (b)", "a placing whose save threw answered " + failed.kind() + " " + failed.detail());
            require(member.count(itemId) == before, "error paths (b)", "the pack holds " + member.count(itemId) + " of " + itemId + " after the failed placing");
            return pause(500).thenCompose(ignored -> MuseumInteriorService.shownKeys(home, townId)).thenCompose(shown -> {
                require(!shown.contains(seat.key()), "error paths (b)", seat.key() + " was recorded although the placing failed before the record");
                return takeOwedBack(home, townId, owner);
            });
        }).thenCompose(owed -> {
            require(owed.size() == 1 && itemId.equals(owed.getFirst().getItemId()), "error paths (b)", "owed after the failed placing: " + owed);
            pack.addItemStack(owed.getFirst());
            return place(interior, member, itemId, cell);
        }).thenAccept(again -> {
            require(again.kind() == MuseumDonations.Kind.DONATED, "error paths (b)", "placing after the failed placing: " + again.kind() + " " + again.detail());
            require(member.count(itemId) == before, "error paths (b)", "the pack holds " + member.count(itemId) + " at the end (was " + before + ")");
            facts.add("A placing of " + seat.key() + " whose save threw after the take recorded nothing and owed the stack (1); placed again normally, nothing left owed.");
        });
    }

    /** The chosen wing (small, with sets and steps) and the fixture town whose Wanted pick lies in it. */
    private static final List<String> SMALL_WINGS = List.of("library", "wardrobe", "trophies");

    private static CompletableFuture<Void> headless(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = com.hypixel.hytale.server.core.universe.Universe.get().getDefaultWorld();
        if (plugin == null || home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
        }
        listen();
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        UUID owner = UUID.randomUUID();
        var pack = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 54);
        var packA = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 18);
        var packB = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 18);
        var strangerPack = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 9);
        var fullPack = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 1);
        MuseumDonations.PackDonor member = new MuseumDonations.PackDonor(owner, "TakeBackCheck", pack);
        MuseumDonations.PackDonor memberA = new MuseumDonations.PackDonor(owner, "MemberA", packA);
        MuseumDonations.PackDonor memberB = new MuseumDonations.PackDonor(owner, "MemberB", packB);
        MuseumDonations.PackDonor stranger = new MuseumDonations.PackDonor(UUID.randomUUID(), "Stranger", strangerPack);
        MuseumDonations.PackDonor fullHanded = new MuseumDonations.PackDonor(owner, "FullPack", fullPack);
        UUID[] town = new UUID[1];
        String[] wingBox = new String[1];
        MuseumSeat[] wanted = new MuseumSeat[1];
        List<MuseumSeat> others = new ArrayList<>();
        World[] interiorBox = new World[1];
        Sticky[] before = new Sticky[1];
        int[] gold = new int[1];
        String[] paid = new String[1];
        int[] records = new int[1];
        List<MuseumSeat> ways = new ArrayList<>();
        java.util.Map<String, String> wayOf = new java.util.LinkedHashMap<>();
        return CompletableFuture.supplyAsync(() -> {
            require(MuseumService.available(), "setup", "the Museum pack is not loaded");
            require(!plan.isEmpty(), "setup", "this server has no generated plan");
            long day = com.hexvane.aetherhaven.reputation.VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore());
            // A fixture town whose Wanted piece this week lies in a small wing with sets and steps: the piece taken
            // back is then the one that crossed the last step, completed its set and its wing, and was the Wanted pick.
            for (String wingId : SMALL_WINGS) {
                MuseumWing wing = MuseumCatalog.current().wing(wingId);
                if (wing == null || wing.exhibits().isEmpty()) {
                    continue;
                }
                boolean seated = true;
                for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                    MuseumSeat seat = plan.seatFor(wingId, exhibit.itemId());
                    seated &= seat != null && useCell(plan, seat) != null
                        && com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(exhibit.itemId()) != null;
                }
                if (!seated) {
                    continue;
                }
                for (int tries = 0; tries < 4000 && town[0] == null; tries++) {
                    UUID candidate = UUID.randomUUID();
                    String pick = MuseumWanted.pick(candidate, null, day);
                    if (pick != null && pick.startsWith(wingId + ":")) {
                        town[0] = candidate;
                        wingBox[0] = wingId;
                        wanted[0] = plan.seatFor(wingId, pick.substring(wingId.length() + 1));
                    }
                }
                if (town[0] != null) {
                    break;
                }
            }
            require(town[0] != null, "setup", "no fixture town found whose Wanted piece lies in " + SMALL_WINGS);
            for (MuseumWing.Exhibit exhibit : MuseumCatalog.current().wing(wingBox[0]).exhibits()) {
                if (!exhibit.itemId().equals(wanted[0].itemId())) {
                    others.add(plan.seatFor(wingBox[0], exhibit.itemId()));
                }
            }
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord record = new TownRecord(town[0], owner, home.getName(), 4096, 128, 4096, 1, 1, System.currentTimeMillis());
            record.setDisplayName("Museum Take-back Fixture");
            tm.putTown(record);
            facts.add("Fixture town " + town[0] + ", wing " + wingBox[0] + " (" + (others.size() + 1) + " pieces), Wanted this week " + wanted[0].key()
                + " (home day " + day + ").");
            return record;
        }, home)
            .thenCompose(record -> MuseumInteriorService.open(home, town[0], new com.hypixel.hytale.math.vector.Transform(0.5, 130.0, 0.5)))
            .thenCompose(interior -> {
                interiorBox[0] = interior;
                CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
                for (MuseumSeat seat : others) {
                    chain = chain.thenCompose(ignored -> {
                        pack.addItemStack(new ItemStack(seat.itemId(), 1));
                        return place(interior, member, seat.itemId(), useCell(plan, seat));
                    }).thenAccept(result -> require(result.kind() == MuseumDonations.Kind.DONATED, "place " + seat.key(), result.kind() + " " + result.detail()));
                }
                return chain;
            })
            .thenCompose(ignored -> {
                gold[0] = coins(pack);
                pack.addItemStack(new ItemStack(wanted[0].itemId(), 1));
                return place(interiorBox[0], member, wanted[0].itemId(), useCell(plan, wanted[0]));
            })
            // ---- 1. The first placing of the Wanted piece: the last step, its set, its wing, the Wanted bonus.
            .thenCompose(first -> {
                require(first.kind() == MuseumDonations.Kind.DONATED, "place the Wanted piece", first.kind() + " " + first.detail());
                return sticky(home, town[0], owner, wanted[0].key());
            })
            .thenCompose(state -> {
                TownRecord record = AetherhavenWorldRegistries.getTownAcrossWorlds(town[0], null);
                TownMuseum.WingState wing = record == null ? null : record.peekMuseum().peekWing(wingBox[0]);
                require(wing != null && wing.completed(), "first placing", "the wing " + wingBox[0] + " is not marked complete");
                require(state.wantedPaid(), "first placing", "the Wanted bonus of " + wanted[0].key() + " was not claimed by its placing");
                String set = wanted[0].setId();
                require(set == null || wing.paidSet(set), "first placing", "the set " + set + " was not paid");
                require(events(town[0], "museum.wingCompleted") == 1, "first placing", "events " + eventLine(town[0]));
                before[0] = state;
                paid[0] = paidEvents(town[0]);
                int earned = coins(pack) - gold[0];
                require(earned > 0, "first placing", "the last placing paid no gold");
                facts.add("1. PLACED " + wanted[0].key() + " last: wing complete, set " + set + " paid, Wanted bonus claimed, " + earned
                    + " gold for its step and set; steps paid " + wing.paidSteps() + "; events " + eventLine(town[0]) + ".");
                gold[0] = coins(pack);
                records[0] = state.records();
                return count(home, interiorBox[0], town[0], records[0], "after the first placing");
            })
            // ---- 2. Take it back.
            .thenCompose(line -> take(interiorBox[0], member, town[0], wanted[0]))
            .thenCompose(outcome -> {
                require(outcome.ok() && !outcome.owed(), "take back", outcome.detail());
                require(member.count(wanted[0].itemId()) == 1, "take back", "the pack holds " + member.count(wanted[0].itemId()) + " of " + wanted[0].itemId());
                return sticky(home, town[0], owner, wanted[0].key());
            })
            .thenCompose(state -> {
                require(state.records() == records[0] - 1, "take back", "the record holds " + state.records() + " pieces, expected " + (records[0] - 1));
                require(state.json().equals(before[0].json()), "take back", "the sticky record moved: before " + before[0].json() + " after " + state.json());
                require(coins(pack) == gold[0], "take back", "gold changed from " + gold[0] + " to " + coins(pack));
                require(paidEvents(town[0]).equals(paid[0]), "take back", "events " + eventLine(town[0]));
                // D5 (m2-fix-give): taking the claimed pick back never moves the week's pick to a second piece, and the
                // Ledger line rests (its bounty is spent).
                TownRecord rec = AetherhavenWorldRegistries.getTownAcrossWorlds(town[0], null);
                long today = MuseumWanted.homeDay(town[0], com.hexvane.aetherhaven.reputation.VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore()));
                String pickNow = rec == null ? null : MuseumWanted.pick(town[0], rec.peekMuseum(), today);
                require(wanted[0].key().equals(pickNow), "take back", "the week's Wanted pick moved from " + wanted[0].key() + " to " + pickNow + " after the take-back");
                require(rec == null || MuseumWanted.wanted(town[0], rec.peekMuseum(), today) == null, "take back", "the Ledger names a Wanted piece again in the same week");
                facts.add("2. TAKEN BACK into the pack: record " + state.records() + " pieces, paid steps, paid sets, completed wing, stages and the Wanted"
                    + " mark exactly as before (the record without its donations read the same), gold the same; the week's pick is still "
                    + pickNow + " and the Ledger names none (D5).");
                return count(home, interiorBox[0], town[0], records[0] - 1, "after the take-back");
            })
            .thenCompose(line -> {
                facts.add("Counted: " + line + ".");
                return settledWorld(home, interiorBox[0], town[0], "after the take-back");
            })
            // ---- 3. Place it again: nothing is paid twice.
            .thenCompose(ignored -> place(interiorBox[0], member, wanted[0].itemId(), useCell(plan, wanted[0])))
            .thenCompose(again -> {
                require(again.kind() == MuseumDonations.Kind.DONATED, "place again", again.kind() + " " + again.detail());
                return sticky(home, town[0], owner, wanted[0].key());
            })
            .thenCompose(state -> {
                require(state.records() == records[0], "place again", "the record holds " + state.records());
                require(state.json().equals(before[0].json()), "place again", "the sticky record moved: before " + before[0].json() + " after " + state.json());
                require(coins(pack) == gold[0], "place again", "the second placing paid " + (coins(pack) - gold[0]) + " gold");
                require(paidEvents(town[0]).equals(paid[0]), "place again", "a set, wing or count event fired again: " + eventLine(town[0]));
                facts.add("3. PLACED AGAIN: 0 gold, no step, set, wing or count event again (events " + eventLine(town[0])
                    + "; the second museum.donated is the placing itself), the sticky record unchanged.");
                return count(home, interiorBox[0], town[0], records[0], "after placing again");
            })
            .thenCompose(line -> MuseumInteriorService.checkContext(home, interiorBox[0], town[0]))
            // ---- 4. One exhibit of every way of showing: place, take back (the thing leaves the world), place again.
            .thenCompose(context -> CompletableFuture.supplyAsync(() -> {
                java.util.Map<String, MuseumSeat> first = MuseumSliceCheck.firstOfEveryWay(context, java.util.Set.of(wingBox[0], "relics"));
                for (java.util.Map.Entry<String, MuseumSeat> entry : first.entrySet()) {
                    if (!entry.getKey().contains("#")) {
                        ways.add(entry.getValue());
                        wayOf.put(entry.getValue().key(), entry.getKey());
                    }
                }
                return ways;
            }, interiorBox[0]))
            .thenCompose(list -> {
                CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
                for (MuseumSeat seat : list) {
                    String way = wayOf.get(seat.key());
                    int[] cell = useCell(plan, seat);
                    String[] empty = new String[1];
                    String[] given = new String[1];
                    double[] wear = new double[1];
                    int[] coinsBefore = new int[1];
                    chain = chain.thenCompose(ignored -> blockAtLater(interiorBox[0], cell))
                        .thenCompose(block -> {
                            empty[0] = block;
                            ItemStack stack = new ItemStack(seat.itemId(), 1);
                            if (stack.getMaxDurability() > 0) {
                                // A worn piece: the stack must come back with its wear, not as a fresh one.
                                stack = stack.withDurability(Math.max(1.0, Math.floor(stack.getMaxDurability() * 0.37)));
                                wear[0] = stack.getDurability();
                            }
                            given[0] = MuseumStacks.encode(stack);
                            pack.addItemStack(stack);
                            return place(interiorBox[0], member, seat.itemId(), cell);
                        })
                        .thenCompose(result -> {
                            require(result.kind() == MuseumDonations.Kind.DONATED, "way " + way, result.kind() + " " + result.detail());
                            records[0]++;
                            return count(home, interiorBox[0], town[0], records[0], "after placing the " + way);
                        })
                        .thenCompose(line -> take(interiorBox[0], member, town[0], seat))
                        .thenCompose(outcome -> {
                            require(outcome.ok() && !outcome.owed(), "take back the " + way, outcome.detail());
                            String back = packStack(pack, seat.itemId());
                            require(given[0] != null && given[0].equals(back), "take back the " + way, "given " + given[0] + ", handed back " + back);
                            records[0]--;
                            return count(home, interiorBox[0], town[0], records[0], "after taking back the " + way);
                        })
                        .thenCompose(line -> blockAtLater(interiorBox[0], cell))
                        .thenCompose(block -> {
                            require(block.equals(empty[0]), "take back the " + way, "the fixture at " + cell[0] + "," + cell[1] + "," + cell[2] + " is " + block
                                + ", it was " + empty[0] + " before the placing");
                            return settledWorld(home, interiorBox[0], town[0], "after taking back the " + way);
                        })
                        .thenCompose(ignored -> {
                            coinsBefore[0] = coins(pack);
                            return place(interiorBox[0], member, seat.itemId(), cell);
                        })
                        .thenCompose(result -> {
                            require(result.kind() == MuseumDonations.Kind.DONATED, "place the " + way + " again", result.kind() + " " + result.detail());
                            require(coins(pack) == coinsBefore[0], "place the " + way + " again", "paid " + (coins(pack) - coinsBefore[0]) + " gold");
                            records[0]++;
                            return count(home, interiorBox[0], town[0], records[0], "after placing the " + way + " again");
                        })
                        .thenAccept(line -> facts.add("4. " + way + " " + seat.key() + " at " + cell[0] + "," + cell[1] + "," + cell[2]
                            + ": placed, taken back (fixture back to " + empty[0] + ", the stack " + (wear[0] > 0 ? "worn to " + wear[0] + " durability " : "")
                            + "handed back exactly), placed again for 0 gold."));
                }
                return chain;
            })
            .thenCompose(ignored -> {
                require(ways.size() >= 8, "ways", "only " + wayOf.values() + " of the eight ways had a free exhibit");
                return count(home, interiorBox[0], town[0], records[0], "after every way");
            })
            .thenCompose(line -> {
                facts.add("Counted after every way: " + line + ".");
                // ---- 5a. Two members take back the same piece at once: exactly one gets it.
                MuseumSeat seat = ways.getFirst();
                CompletableFuture<Outcome> a = take(interiorBox[0], memberA, town[0], seat);
                CompletableFuture<Outcome> b = take(interiorBox[0], memberB, town[0], seat);
                return a.thenCombine(b, (oa, ob) -> {
                    int got = memberA.count(seat.itemId()) + memberB.count(seat.itemId());
                    require(oa.ok() != ob.ok() && got == 1, "two take-backs at once", "A " + oa.detail() + ", B " + ob.detail() + ", stacks handed out " + got);
                    records[0]--;
                    facts.add("5a. TWO MEMBERS took back " + seat.key() + " at once: one got it (" + (oa.ok() ? "A" : "B") + "), the other was told \""
                        + (oa.ok() ? ob.detail() : oa.detail()) + "\"; 1 stack handed out in all.");
                    return seat;
                });
            })
            .thenCompose(seat -> count(home, interiorBox[0], town[0], records[0], "after two take-backs at once").thenApply(line -> seat))
            .thenCompose(seat -> {
                // ---- 5b. A take-back and a placing of the same piece at once. Whoever holds the reservation first wins;
                // the other is turned away or follows. Two copies exist; none may be lost or doubled.
                var holder = memberA.count(seat.itemId()) > 0 ? memberA : memberB;
                var other = holder == memberA ? memberB : memberA;
                return place(interiorBox[0], holder, seat.itemId(), useCell(plan, seat)).thenCompose(placed -> {
                    require(placed.kind() == MuseumDonations.Kind.DONATED, "race setup", placed.kind() + " " + placed.detail());
                    (other == memberA ? packA : packB).addItemStack(new ItemStack(seat.itemId(), 1));
                    CompletableFuture<Outcome> taking = take(interiorBox[0], holder, town[0], seat);
                    CompletableFuture<MuseumDonations.Result> placing = place(interiorBox[0], other, seat.itemId(), useCell(plan, seat));
                    return taking.thenCombine(placing, (t, p) -> new Object[] {t, p});
                }).thenCompose(pair -> sticky(home, town[0], owner, "").thenCompose(state -> {
                    Outcome t = (Outcome) pair[0];
                    MuseumDonations.Result p = (MuseumDonations.Result) pair[1];
                    TownRecord record = AetherhavenWorldRegistries.getTownAcrossWorlds(town[0], null);
                    boolean shown = record != null && record.peekMuseum().donation(seat.wingId(), seat.itemId()) != null;
                    int held = memberA.count(seat.itemId()) + memberB.count(seat.itemId());
                    require(held + (shown ? 1 : 0) == 2, "take-back against a placing", "take-back " + t.detail() + ", placing " + p.kind() + " " + p.detail()
                        + ": " + held + " in the packs and " + (shown ? "1" : "0") + " on show, of 2");
                    records[0] = state.records();
                    facts.add("5b. A TAKE-BACK AND A PLACING of " + seat.key() + " at once: take-back " + (t.ok() ? "took it" : "turned away (" + t.detail() + ")")
                        + ", placing " + p.kind() + "; " + held + " in the packs and " + (shown ? 1 : 0) + " on show, of the 2 copies.");
                    return count(home, interiorBox[0], town[0], records[0], "after the race");
                })).thenCompose(line -> settledWorld(home, interiorBox[0], town[0], "after the race").thenApply(ignored -> line));
            })
            .thenCompose(line -> {
                // ---- 6. A stranger, and a record given for good (no stack).
                MuseumSeat seat = ways.get(1);
                return take(interiorBox[0], stranger, town[0], seat).thenCompose(outcome -> {
                    require(!outcome.ok() && stranger.count(seat.itemId()) == 0, "stranger", outcome.detail());
                    return CompletableFuture.supplyAsync(() -> {
                        TownRecord record = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(town[0]);
                        TownMuseum.Donation donation = record.getMuseum().donation(seat.wingId(), seat.itemId());
                        require(donation != null, "given for good", seat.key() + " is not on show");
                        String saved = donation.stack();
                        donation.setStack(null);
                        boolean possible = possible(record.getMuseum(), seat.wingId(), seat.itemId());
                        require(!possible, "given for good", "a record without a stack can be taken back");
                        return saved;
                    }, home).thenCompose(saved -> take(interiorBox[0], member, town[0], seat).thenCompose(forGood -> {
                        require(!forGood.ok(), "given for good", forGood.detail());
                        return CompletableFuture.supplyAsync(() -> {
                            TownRecord record = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(town[0]);
                            TownMuseum.Donation donation = record.getMuseum().donation(seat.wingId(), seat.itemId());
                            require(donation != null, "given for good", "the record went although it has no stack");
                            donation.setStack(saved);
                            return forGood.detail();
                        }, home);
                    })).thenApply(detail -> {
                        facts.add("6. A STRANGER was refused (" + outcome.detail() + "); a record with no stack has no Take back and was refused (" + detail + ").");
                        return seat;
                    });
                });
            })
            // ---- 6b (m2-fix-give, rules 7 and the extras review): the error paths, driven by injected failures.
            .thenCompose(seat -> failurePaths(home, interiorBox[0], town[0], owner, member, pack, seat, plan, facts).thenApply(ignored -> seat))
            .thenCompose(seat -> {
                // ---- 7. A full pack: the stack is owed in the town record, handed over at the Door.
                // The one slot holds another exhibit of the fixture wing, so the stack taken back cannot join it.
                fullPack.addItemStack(new ItemStack(others.getFirst().itemId(), 1));
                require(!ItemStack.isEmpty(fullPack.getItemStack((short) 0)), "full pack", "the filler did not go in");
                return take(interiorBox[0], fullHanded, town[0], seat).thenCompose(outcome -> {
                    require(outcome.ok() && outcome.owed() && fullHanded.count(seat.itemId()) == 0, "full pack", outcome.detail());
                    records[0]--;
                    return pause(500).thenCompose(ignored -> sticky(home, town[0], owner, ""));
                }).thenCompose(state -> {
                    require(state.owed() == 1, "full pack", state.owed() + " stacks owed to the member");
                    facts.add("7. A FULL PACK: " + seat.key() + " taken back and owed in the town record (1 stack for the member, handed over at the Door).");
                    return count(home, interiorBox[0], town[0], records[0], "at the end");
                });
            })
            .thenCompose(line -> {
                facts.add("Counted at the end: " + line + ". Events of the town: " + eventLine(town[0]) + ".");
                return sticky(home, town[0], owner, wanted[0].key());
            })
            .thenAccept(end -> {
                try {
                    java.nio.file.Files.writeString(marker(), town[0] + "\n" + owner + "\n" + records[0] + "\n" + wanted[0].key() + "\n" + end.json());
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("marker: " + e.getMessage());
                }
            });
    }

    /**
     * {@code /ah test museumtakebackafter}, after a restart in the same folder: the take-backs were saved. The record
     * holds what it held at the end, the sticky part (steps, sets, wing, stages, Wanted marks) is what it was, the
     * stack owed is still owed, and the galleries show exactly the record.
     */
    static final class CheckAfter extends com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand {
        CheckAfter() {
            super("museumtakebackafter", "Museum take-back after a restart: the record and the galleries as they were left");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(com.hypixel.hytale.server.core.command.system.CommandContext ctx) {
            java.util.function.Consumer<String> report = said -> {
                String text = MuseumInteriorService.checkLine(said);
                ctx.sendMessage(Message.raw(text));
                LOG.atInfo().log(text);
            };
            World home = com.hypixel.hytale.server.core.universe.Universe.get().getDefaultWorld();
            List<String> lines;
            try {
                lines = java.nio.file.Files.readAllLines(marker());
            } catch (java.io.IOException | RuntimeException e) {
                report.accept(AFTER_PREFIX + "FAIL at setup: no marker of museumtakeback in this folder (" + e.getMessage() + ")");
                return CompletableFuture.completedFuture(null);
            }
            UUID townId = UUID.fromString(lines.get(0));
            UUID owner = UUID.fromString(lines.get(1));
            int expected = Integer.parseInt(lines.get(2));
            String wantedKey = lines.get(3);
            World[] interior = new World[1];
            return sticky(home, townId, owner, wantedKey).thenCompose(state -> {
                require(state.records() == expected, "record", state.records() + " pieces in the record, " + expected + " at the end of the first boot");
                require(state.owed() == 1, "owed", state.owed() + " stacks owed to the member");
                require(state.wantedPaid(), "Wanted", "the Wanted mark of " + wantedKey + " is gone");
                require(lines.size() > 4 && state.json().equals(lines.get(4)), "sticky", "the record without its donations is not what was saved: " + state.json());
                return MuseumInteriorService.open(home, townId, new com.hypixel.hytale.math.vector.Transform(0.5, 130.0, 0.5));
            }).thenCompose(world -> {
                interior[0] = world;
                return count(home, world, townId, expected, "after the restart");
            }).thenCompose(line -> settledWorld(home, interior[0], townId, "after the restart").thenApply(ignored -> line))
                .orTimeout(90, TimeUnit.SECONDS)
                .handle((line, error) -> {
                    report.accept(error == null ? AFTER_PREFIX + "PASS. The saved record after the restart: " + expected + " pieces, 1 stack owed, the Wanted mark kept."
                        + " Counted after the Door's open: " + line + ". A full reconcile found nothing to do."
                        : AFTER_PREFIX + "FAIL at " + root(error).getMessage());
                    return null;
                });
        }
    }
}
