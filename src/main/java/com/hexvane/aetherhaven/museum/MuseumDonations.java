package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.shopspot.ShopSpotItemDelivery;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Donating at a display or at the donation crate. The one handler behind the block Use, the crate and the in-server
 * check.
 *
 * <p>Two worlds are involved: the donor and the display are in the room's world, the town record lives in the town's
 * world. Each step runs as a task on the thread of the world it touches (never inside a ticking system):
 * <ol>
 * <li>room: count what the donor carries;
 * <li>town: membership and the rules; the exhibit is reserved so a second member acting now is turned away;
 * <li>room: take the item out of the pack, see which reward steps would fit;
 * <li>town: write the donation, mark reward steps paid, save, release the reservation;
 * <li>room: hand over rewards, stand the exhibit on its display, tell the donor.
 * </ol>
 * The item is taken before the record is written and handed back if the record refuses, so it is never lost and never
 * shown twice. When the room is the town's own world the same steps simply run on one thread.
 */
public final class MuseumDonations {
    public static final String SPARKLE = "Block_Gem_Sparks";
    /** The pocket Collector's Ledger item (m2-art-furniture). Until its file exists it is simply not handed out. */
    public static final String POCKET_LEDGER = "Aetherhaven_Museum_Pocket_Ledger";
    /** The sticky mark in {@code TownMuseum.stages} that says a town was handed its pocket Ledger. */
    public static final String POCKET_LEDGER_MARK = "core_pocket_ledger";
    private static final String LANG = MuseumService.LANG;
    /** The mounts' own bundle, {@code aetherhaven_museum_mounts.lang}. */
    private static final String MOUNTS = "aetherhaven_museum_mounts.";
    /** m2-fix-give's own bundle, {@code aetherhaven_museum_give.lang}. */
    static final String GIVE = "aetherhaven_museum_give.";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** Exhibits being donated right now, as townId:wingId:itemId. */
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();

    private MuseumDonations() {}

    /** Whoever is donating. Every method except {@link #tell} runs on the room's thread. */
    public interface Donor {
        @Nonnull
        UUID uuid();

        @Nonnull
        String name();

        boolean present();

        int count(@Nonnull String itemId);

        boolean takeOne(@Nonnull String itemId);

        /** How many of the item the donor holds IN THE HAND. A display takes its exhibit only from there. */
        default int held(@Nonnull String itemId) {
            return count(itemId);
        }

        /** Takes one of the item out of the hand. */
        default boolean takeHeld(@Nonnull String itemId) {
            return takeOne(itemId);
        }

        /** The item id in the hand right now, or null for an empty hand or a hand that is not known. */
        @Nullable
        default String heldItemId() {
            return null;
        }

        /**
         * Takes one of the item out of the hand and returns the very stack that left it (its quality, wear and
         * metadata kept), or null when nothing was taken.
         */
        @Nullable
        default ItemStack takeHeldStack(@Nonnull String itemId) {
            return takeHeld(itemId) ? new ItemStack(itemId, 1) : null;
        }

        /** The same out of the whole pack (the Prep Desk). */
        @Nullable
        default ItemStack takeOneStack(@Nonnull String itemId) {
            return takeOne(itemId) ? new ItemStack(itemId, 1) : null;
        }

        /** Room thread. Opens the Placard of a mount or a habitat for this donor; false when no page was opened. */
        default boolean placard(@Nonnull UUID townId, @Nonnull String roomId, @Nullable String mountId, @Nullable String habitatId) {
            return false;
        }

        /** Room thread. Opens the Prep Desk's report for this donor; false when no page was opened. */
        default boolean prepReport(@Nonnull UUID townId, @Nonnull MuseumPrepReportPage.Report report) {
            return false;
        }

        boolean fits(@Nonnull List<ItemStack> stacks);

        /** Puts the stacks in the pack; whatever does not fit lands at the donor's feet (or at {@code fallback}). */
        void give(@Nonnull List<ItemStack> stacks, @Nonnull World room, @Nonnull Vector3d fallback);

        /**
         * m2-fix-give. Puts the stacks in the pack and RETURNS what did not fit, dropping nothing: the caller owes it in
         * the town record (rules 11: nothing is left on a gallery floor).
         */
        @Nonnull
        default List<ItemStack> giveFitting(@Nonnull List<ItemStack> stacks) {
            // A donor that cannot say what fits: everything is owed (handed over at the Door), nothing is dropped.
            return new ArrayList<>(stacks);
        }

        /**
         * m2-fix-give, decision D1. How many of the item the Prep Desk may take: storage and backpack only, never worn
         * armour, the utility slot or the hotbar.
         */
        default int deskCount(@Nonnull String itemId) {
            return count(itemId);
        }

        /** m2-fix-give, decision D1. Takes one of the item from storage or backpack only (the Prep Desk). */
        @Nullable
        default ItemStack takeDeskStack(@Nonnull String itemId) {
            return takeOneStack(itemId);
        }

        /**
         * m2-fix-give, decision D6. Room thread, right after stacks left or entered the inventory: writes the donor's
         * file now, before the town record that mirrors the change is saved. A pack with nobody attached has no file.
         */
        default void saveNow() {}

        /** Any thread. */
        void tell(@Nonnull Message message);

        /** A sound for the donor when an exhibit goes on show. */
        default void cheer() {}

        /** m2-play-code: the lore notes this donor has read ({@link MuseumNotesRead}); empty for a pack. Room thread. */
        @Nonnull
        default Set<String> notesRead() {
            return Set.of();
        }
    }

    public enum Kind { DONATED, SHOWN, EMPTY, REFUSED, NOT_A_DISPLAY, NOTHING }

    /** What a Use did. {@code donated} lists the item ids now on show because of it. */
    public record Result(@Nonnull Kind kind, @Nonnull List<String> donated, @Nonnull String detail) {
        static Result of(Kind kind, String detail) {
            return new Result(kind, List.of(), detail);
        }
    }

    // ------------------------------------------------------------------------------------------------ entry points

    /**
     * Room thread. Using the display block at this cell: a mount, a Set Plaque, a hatch, a gate or a board of the
     * generated plan (Museum 2), else a display of the first museum's layout.
     */
    @Nonnull
    public static CompletableFuture<Result> useDisplay(@Nonnull World room, @Nonnull Donor donor, int x, int y, int z) {
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        if (!plan.isEmpty()) {
            MuseumMount mount = plan.mountAt(x, y, z);
            MuseumHabitat habitat = mount == null ? plan.habitatAt(x, y, z) : null;
            if (mount != null || habitat != null) {
                return useMount(room, donor, plan, mount, habitat);
            }
        }
        MuseumInteriorLayout.Slot slot = MuseumInteriorLayout.current().slotAt(x, y, z);
        if (slot == null) {
            donor.tell(Message.translation(LANG + "display.unknown"));
            return CompletableFuture.completedFuture(Result.of(Kind.NOT_A_DISPLAY, "no slot at " + x + "," + y + "," + z));
        }
        return run(room, donor, null, List.of(Spot.of(slot)), false, false);
    }

    /**
     * Room thread. One mount (or one habitat) is one Use target with one or more seats; the item in the hand picks
     * the seat (DESIGN 4.4: a mount cell maps to a list, the held item or an alias picks). Something that belongs on
     * none of its seats is left in the hand and the donor is told; an empty hand reads the mount.
     */
    private static CompletableFuture<Result> useMount(
        World room, Donor donor, MuseumPlanGenerator.Plan plan, @Nullable MuseumMount mount, @Nullable MuseumHabitat habitat
    ) {
        List<MuseumSeat> seats = new ArrayList<>();
        for (MuseumSeat seat : mount != null ? mount.seats() : habitat.residents()) {
            if (seat.itemId() != null) {
                seats.add(seat);
            }
        }
        String roomId = mount != null ? mount.roomId() : habitat.roomId();
        String where = mount != null ? "mount " + mount.key() : "habitat " + habitat.key();
        if (seats.isEmpty()) {
            donor.tell(Message.translation(MOUNTS + "spare"));
            return CompletableFuture.completedFuture(Result.of(Kind.NOTHING, where + " is spare: nothing belongs on it yet"));
        }
        // Rules 10 (m2-fix-give): every seat whose OWN exhibit is in the hand comes first, then the seats that take it as
        // an alias; the town thread then picks the first of them that is not on show yet, so an alias never blocks the
        // seat that really wants the item and a shown seat never swallows a second copy.
        List<Spot> candidates = new ArrayList<>();
        for (MuseumSeat seat : seats) {
            if (donor.held(seat.itemId()) > 0) {
                candidates.add(Spot.of(seat, seat.itemId()));
            }
        }
        for (MuseumSeat seat : seats) {
            for (String id : seat.alsoAccepts()) {
                if (donor.held(id) > 0) {
                    candidates.add(Spot.of(seat, id));
                    break;
                }
            }
        }
        if (!candidates.isEmpty()) {
            return run(room, donor, plan, candidates, false, candidates.size() > 1);
        }
        String held = donor.heldItemId();
        if (mount != null && held != null && keptFrom(mount, held)) {
            // hkmuseum (after the candidates, so a gift from the pack is never stopped): a reserved seat refuses what it does not accept, in plain words; the item stays in the hand.
            donor.tell(Message.translation(MOUNTS + "seatKept").param("item", Message.translation(itemNameKey(held))));
            UUID town = MuseumInteriorService.townIdOf(room);
            if (town != null) {
                donor.placard(town, mount.roomId(), mount.id(), null);
            }
            return CompletableFuture.completedFuture(Result.of(Kind.REFUSED, held + " is not accepted by a reserved seat of mount " + mount.key()));
        }
        UUID townId = MuseumInteriorService.townIdOf(room);
        if (donor.heldItemId() == null && townId != null) {
            // m2-play-code: an empty hand on a mount with a note this member has READ and the town does not show yet
            // lodges it (one per Use, before the Placard): the Curator copies it out, nothing leaves the pack.
            Spot lodge = lodgeable(townId, donor, seats);
            if (lodge != null) {
                return run(room, new CopyDonor(donor, lodge.itemId()), plan, List.of(lodge), false, false);
            }
        }
        boolean placard = townId != null && donor.placard(townId, roomId, mount == null ? null : mount.id(), habitat == null ? null : habitat.id());
        String inHand = donor.heldItemId();
        if (inHand != null) {
            // Something else is in the hand. It stays there, and the donor learns why.
            if (!placard) {
                donor.tell(Message.translation(MOUNTS + "wrongMount").param("item", Message.translation(itemNameKey(inHand))));
            }
            return CompletableFuture.completedFuture(Result.of(Kind.REFUSED, inHand + " does not belong on " + where));
        }
        if (placard) {
            return CompletableFuture.completedFuture(Result.of(Kind.EMPTY, "the placard of " + where + " was opened"));
        }
        // An empty hand and no Placard yet: today's line about the first seat that is still waiting.
        List<Spot> spots = new ArrayList<>();
        for (MuseumSeat seat : seats) {
            spots.add(Spot.of(seat, seat.itemId()));
        }
        return run(room, donor, plan, spots, false, true);
    }

    /**
     * m2-play-code. Room thread. The first seat of this mount whose exhibit is a lore note the donor has read, that
     * the town does not show yet, when the donor is a member: a quick look at the live record (the town's own thread
     * decides again, so a race only gives the usual "already on show" line). Null when there is none.
     */
    @Nullable
    private static Spot lodgeable(@Nonnull UUID townId, @Nonnull Donor donor, @Nonnull List<MuseumSeat> seats) {
        Set<String> read = donor.notesRead();
        if (read.isEmpty()) {
            return null;
        }
        TownRecord town = AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
        if (town == null || !town.hasMemberOrOwner(donor.uuid())) {
            return null;
        }
        TownMuseum museum = town.peekMuseum();
        for (MuseumSeat seat : seats) {
            String itemId = seat.itemId();
            MuseumWing wing = MuseumCatalog.current().wing(seat.wingId());
            if (itemId == null || wing == null || !wing.has(itemId) || !read.contains(itemId)
                || !MuseumNotesRead.isNote(com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(itemId))) {
                continue;
            }
            if (!MuseumPolicy.shown(museum, wing, itemId)) {
                return Spot.of(seat, itemId);
            }
        }
        return null;
    }

    /**
     * hkmuseum. Pure, apart from the kind table: whether the held item has no seat on this mount and a reserved seat of
     * the mount's kind (its {@code accepts}) refuses it. A mount with no reserved seat never answers true, so its old
     * lines are unchanged.
     */
    static boolean keptFrom(@Nonnull MuseumMount mount, @Nonnull String heldItemId) {
        return keptFrom(MuseumFixtureKinds.of(mount.kind()), mount, heldItemId);
    }

    static boolean keptFrom(@Nullable MuseumFixtureKind kind, @Nonnull MuseumMount mount, @Nonnull String heldItemId) {
        if (!MuseumSeatAccepts.anyReserved(kind)) {
            return false;
        }
        boolean refused = false;
        for (MuseumSeat seat : mount.seats()) {
            if (seat.itemId() != null && seat.takes(heldItemId)) {
                return false;
            }
            MuseumFixtureKind.Seat own = kind.seat(seat.seat());
            refused |= own != null && own.reserved() && !MuseumSeatAccepts.takes(own, heldItemId);
        }
        return refused;
    }

    private static List<String> idsOf(MuseumSeat seat) {
        List<String> ids = new ArrayList<>();
        ids.add(seat.itemId());
        ids.addAll(seat.alsoAccepts());
        return ids;
    }

    /**
     * Room thread. Using the Prep Desk or the old donation crate: everything carried that the Museum lacks, each to
     * its own place. With a generated plan that is every bound seat of it; else the first museum's slots.
     */
    @Nonnull
    public static CompletableFuture<Result> useCrate(@Nonnull World room, @Nonnull Donor donor) {
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        if (plan.isEmpty()) {
            List<Spot> spots = new ArrayList<>();
            for (MuseumInteriorLayout.Slot slot : MuseumInteriorLayout.current().slots()) {
                spots.add(Spot.of(slot));
            }
            return run(room, donor, null, spots, true, false);
        }
        List<Spot> spots = new ArrayList<>();
        for (MuseumSeat seat : plan.seats()) {
            if (seat.itemId() == null) {
                continue;
            }
            String carried = seat.itemId();
            for (String id : idsOf(seat)) {
                if (donor.deskCount(id) > 0) {
                    carried = id;
                    break;
                }
            }
            spots.add(Spot.of(seat, carried));
        }
        return run(room, donor, plan, spots, true, false);
    }

    // ------------------------------------------------------------------------------------------------ the pipeline

    /**
     * One place a gift may go: a slot of the first museum's layout, or a seat of a generated plan. {@code itemId} is
     * the exhibit (what the record is keyed by); {@code heldId} is what the donor really carries for it, the exhibit
     * itself or one of its aliases.
     */
    private record Spot(
        String wingId, String itemId, String heldId, double x, double y, double z,
        @Nullable MuseumInteriorLayout.Slot slot, @Nullable MuseumSeat seat
    ) {
        static Spot of(MuseumInteriorLayout.Slot slot) {
            return new Spot(slot.wingId(), slot.itemId(), slot.itemId(), slot.pointX(), slot.pointY(), slot.pointZ(), slot, null);
        }

        static Spot of(MuseumSeat seat, String heldId) {
            return new Spot(seat.wingId(), seat.itemId(), heldId, seat.x(), seat.y(), seat.z(), null, seat);
        }

        /** The slot key of DESIGN 4.4, {@code wing:itemId}. */
        String key() {
            return wingId + ":" + itemId;
        }
    }

    /** {@code given[0]} is the very stack that left the donor's hand or pack, once it has. */
    private record Choice(Spot spot, MuseumWing wing, ItemStack[] given) {}

    private record Decision(@Nullable Result stop, List<Choice> reserved, List<MuseumWing> wings) {}

    private record Taken(List<Choice> taken, List<Choice> missed, Map<String, Boolean> rewardFits) {}

    /**
     * {@code paidNow} names the reward steps this donation marked paid, as wingId to the steps' paidStep numbers.
     * {@code snapshot} is the town record as it stood right after the writing, for the shows; {@code sets} are the
     * sets this placing completed, as {@code wing:setId}.
     */
    private record Recorded(
        List<Choice> shown, List<Choice> refused, List<ItemStack> rewards, boolean rewardWaiting, List<MuseumWing> completed,
        Map<String, List<Integer>> paidNow, @Nullable TownMuseum snapshot, List<String> sets, List<ItemStack> stickyRewards,
        int stepReputation, int stickyReputation
    ) {
        Recorded(
            List<Choice> shown, List<Choice> refused, List<ItemStack> rewards, boolean rewardWaiting, List<MuseumWing> completed,
            Map<String, List<Integer>> paidNow, @Nullable TownMuseum snapshot, List<String> sets
        ) {
            this(shown, refused, rewards, rewardWaiting, completed, paidNow, snapshot, sets, List.of(), 0, 0);
        }
    }

    /**
     * Rules 7 (m2-fix-give). The pipeline failed somewhere after the take: whatever left the hand and is neither in the
     * record nor handed back is owed in the town record (the Door hands it over); steps marked a moment ago are opened
     * again so they wait in the Ledger. Nothing is owed twice: {@code settled} is set once the hand-over has run.
     */
    private static void oweAfterFailure(
        World home, UUID townId, Donor donor, @Nullable Taken taken, @Nullable Recorded recorded, java.util.concurrent.atomic.AtomicBoolean settled
    ) {
        try {
            if (taken == null || taken.taken().isEmpty() || settled.get()) {
                return;
            }
            List<ItemStack> back = new ArrayList<>();
            if (recorded == null) {
                // Nothing was recorded: every stack that left the hand is owed.
                for (Choice choice : taken.taken()) {
                    if (choice.given()[0] != null) {
                        back.add(choice.given()[0]);
                    }
                }
                if (!back.isEmpty()) {
                    owe(home, townId, donor.uuid(), back);
                    LOG.atWarning().log("Museum: a placing by %s in town %s failed after the take; %s stacks are owed in the town record", donor.name(), townId, back.size());
                }
                return;
            }
            for (Choice choice : recorded.refused()) {
                if (choice.given()[0] != null) {
                    back.add(choice.given()[0]);
                }
            }
            // The rewards were not handed over: the reopened steps wait, the sticky ones (sets, the Ledger, a bounty) are owed.
            donorLeft(home, townId, donor, back, recorded);
        } catch (RuntimeException e) {
            LOG.atSevere().withCause(e).log("Museum: a failed placing by %s in town %s could not owe its stacks", donor.name(), townId);
        }
    }

    /** Every exhibit recorded since this server started, as townId:wingId:itemId. Only ever added to. */
    private static final Set<String> PLACED = ConcurrentHashMap.newKeySet();
    /** Items owed to a donor who had left the room when they were to be handed back. Given on their next Use. */
    private static final Map<UUID, List<ItemStack>> OWED = new ConcurrentHashMap<>();

    /**
     * Any thread. Whether this exhibit was recorded since the server started. A reconcile that works from an older
     * picture of the town record asks this, so an exhibit placed meanwhile is never swept off its display.
     */
    static boolean placedSinceStart(@Nonnull UUID townId, @Nonnull String slotKey) {
        return PLACED.contains(townId + ":" + slotKey);
    }

    private static CompletableFuture<Result> run(
        World room, Donor donor, @Nullable MuseumPlanGenerator.Plan plan, List<Spot> slots, boolean crate, boolean firstMissing
    ) {
        UUID townId = MuseumInteriorService.townIdOf(room);
        World home = townId == null ? null : MuseumInteriorService.homeOf(townId);
        if (townId == null || home == null) {
            donor.tell(Message.translation(LANG + "display.noTown"));
            return CompletableFuture.completedFuture(Result.of(Kind.REFUSED, "this room belongs to no loaded town"));
        }
        // A donation keeps the galleries awake, also when nobody stands inside (a check, or a donor on the way out).
        MuseumInteriorLifecycle.touch(townId);
        // Taken out of the map only when there is a place to hand them over, so they can never fall between.
        List<ItemStack> owed = donor.present() && !slots.isEmpty() ? OWED.remove(donor.uuid()) : null;
        if (owed != null && !owed.isEmpty()) {
            // Rules 11: what does not fit stays owed (in memory, as before), never dropped on the floor.
            List<ItemStack> rest = donor.giveFitting(owed);
            if (!rest.isEmpty()) {
                oweInMemory(donor.uuid(), rest);
            }
            if (rest.size() < owed.size()) {
                donor.saveNow();
            }
        }
        // A display takes its exhibit from the hand only; the crate takes everything carried.
        Map<String, Integer> held = new HashMap<>();
        Map<String, Integer> carried = new HashMap<>();
        for (Spot slot : slots) {
            // D1: the Prep Desk counts storage and backpack only; a display counts the hand (the pack only for the
            // "hold it out" line).
            int inPack = crate ? donor.deskCount(slot.heldId()) : donor.count(slot.heldId());
            carried.put(slot.heldId(), inPack);
            held.put(slot.heldId(), crate ? inPack : donor.held(slot.heldId()));
        }
        int unplaceable = crate ? carriedWithoutDisplay(donor, plan) : 0;
        CompletableFuture<Decision> decided;
        try {
            decided = CompletableFuture.supplyAsync(() -> decide(home, townId, donor, slots, held, carried, crate, unplaceable, firstMissing), home);
        } catch (RuntimeException refused) {
            donor.tell(Message.translation(LANG + "display.noTown"));
            return CompletableFuture.completedFuture(Result.of(Kind.REFUSED, "the town's world takes no work: " + refused));
        }
        return decided.thenCompose(decision -> {
            if (decision.stop() != null) {
                return CompletableFuture.completedFuture(decision.stop());
            }
            // Rules 7 (m2-fix-give): what has left the hand is tracked until it is shown, handed back or owed, so a
            // room that refuses the hand-over task, or anything that throws after the take, owes it instead of losing it.
            java.util.concurrent.atomic.AtomicReference<Taken> takenRef = new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicReference<Recorded> recordedRef = new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicBoolean settled = new java.util.concurrent.atomic.AtomicBoolean();
            return CompletableFuture.supplyAsync(() -> {
                    Taken taken = take(donor, decision, crate);
                    takenRef.set(taken);
                    return taken;
                }, room)
                .thenCompose(taken -> {
                    CompletableFuture<Recorded> recording;
                    try {
                        recording = CompletableFuture.supplyAsync(() -> record(home, townId, donor, plan, decision, taken), home);
                    } catch (RuntimeException refused) {
                        // The town's world stopped taking work after the item left the pack: nothing was recorded,
                        // so the item goes straight back.
                        release(townId, decision.reserved());
                        LOG.atWarning().withCause(refused).log("Museum: the world of town %s refused the record; %s items handed back to %s",
                            townId, taken.taken().size(), donor.name());
                        Recorded nothing = new Recorded(List.of(), taken.taken(), List.of(), false, List.of(), Map.of(), null, List.of());
                        recordedRef.set(nothing);
                        return CompletableFuture.supplyAsync(() -> show(room, home, townId, donor, plan, nothing, crate, settled), room);
                    }
                    return recording.thenCompose(recorded -> {
                        recordedRef.set(recorded);
                        return wakeSeats(room, recorded)
                            .thenCompose(awake -> CompletableFuture.supplyAsync(() -> show(room, home, townId, donor, plan, recorded, crate, settled), room));
                    });
                })
                .exceptionally(error -> {
                    // Whatever broke, nothing may stay reserved.
                    release(townId, decision.reserved());
                    LOG.atWarning().withCause(error).log("Museum donation failed for %s in town %s", donor.name(), townId);
                    // A throw inside take() after stacks left the hand leaves takenRef empty: the reserved choices
                    // whose stack was already taken stand in for it.
                    Taken taken = takenRef.get();
                    if (taken == null) {
                        List<Choice> left = new ArrayList<>();
                        for (Choice choice : decision.reserved()) {
                            if (choice.given()[0] != null) {
                                left.add(choice);
                            }
                        }
                        taken = new Taken(left, List.of(), Map.of());
                    }
                    oweAfterFailure(home, townId, donor, taken, recordedRef.get(), settled);
                    return Result.of(Kind.REFUSED, "error: " + error);
                });
        }).exceptionally(error -> {
            LOG.atWarning().withCause(error).log("Museum donation could not be decided for %s in town %s", donor.name(), townId);
            return Result.of(Kind.REFUSED, "error: " + error);
        });
    }

    /** Room thread. How many different exhibits the donor carries that have no display anywhere in the galleries. */
    private static int carriedWithoutDisplay(Donor donor, @Nullable MuseumPlanGenerator.Plan plan) {
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        int count = 0;
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                boolean placed = plan != null ? plan.seatFor(wing.id(), exhibit.itemId()) != null : layout.slotFor(wing.id(), exhibit.itemId()) != null;
                if (!placed && donor.deskCount(exhibit.itemId()) > 0) {
                    count++;
                }
            }
        }
        return count;
    }

    /** Town thread. Membership and the rules; reserves what may be donated. */
    private static Decision decide(
        World home, UUID townId, Donor donor, List<Spot> slots, Map<String, Integer> held,
        Map<String, Integer> inPack, boolean crate, int unplaceable, boolean firstMissing
    ) {
        List<Choice> reserved = new ArrayList<>();
        try {
            return decide(home, townId, donor, slots, held, inPack, crate, unplaceable, firstMissing, reserved);
        } catch (RuntimeException e) {
            // A failure while deciding must never leave an exhibit reserved.
            release(townId, reserved);
            throw e;
        }
    }

    private static Decision decide(
        World home, UUID townId, Donor donor, List<Spot> given, Map<String, Integer> held,
        Map<String, Integer> inPack, boolean crate, int unplaceable, boolean firstMissing, List<Choice> reserved
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownRecord town = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
        if (town == null) {
            donor.tell(Message.translation(LANG + "display.noTown"));
            return stop(Kind.REFUSED, "the town is gone");
        }
        boolean member = town.hasMemberOrOwner(donor.uuid());
        TownMuseum museum = town.peekMuseum();
        MuseumCatalog catalog = MuseumCatalog.current();
        if (!MuseumPlanGenerator.current().isEmpty() && MuseumInteriorService.stale(museum)) {
            // m2-glue: the plan changed while somebody was inside. These galleries are the old ones; the new plan's
            // mounts are not where the visitor sees them, so nothing is placed until the interior was opened empty
            // and rebuilt. The find stays in the hand.
            donor.tell(Message.translation("aetherhaven_museum_glue.rearranged"));
            return stop(Kind.REFUSED, "the galleries were built from another plan; they are rebuilt at the next opening of the empty interior");
        }
        if (crate && !member) {
            donor.tell(Message.translation(LANG + "display.membersOnly"));
            return stop(Kind.REFUSED, "not a member");
        }
        List<Spot> slots = given;
        if (firstMissing && !crate && given.size() > 1) {
            // An empty hand on a mount of several seats: speak about the first seat that is still waiting.
            Spot pick = given.getFirst();
            for (Spot spot : given) {
                MuseumWing wing = catalog.wing(spot.wingId());
                if (wing != null && wing.has(spot.itemId()) && !MuseumPolicy.shown(museum, wing, spot.itemId())) {
                    pick = spot;
                    break;
                }
            }
            slots = List.of(pick);
        }
        List<MuseumWing> wings = new ArrayList<>();
        for (Spot slot : slots) {
            MuseumWing wing = catalog.wing(slot.wingId());
            MuseumWing.Exhibit exhibit = wing == null ? null : wing.exhibit(slot.itemId());
            int carried = held.getOrDefault(slot.heldId(), 0);
            if (wing == null || exhibit == null) {
                if (!crate) {
                    donor.tell(Message.translation(LANG + "display.unknown"));
                    return stop(Kind.NOT_A_DISPLAY, "the wing or exhibit is not in this game");
                }
                continue;
            }
            Message item = Message.translation(itemNameKey(slot.itemId()));
            if (MuseumPolicy.shown(museum, wing, slot.itemId())) {
                if (!crate) {
                    TownMuseum.Donation donation = museum == null ? null : museum.donation(wing.id(), slot.itemId());
                    donor.tell(filledLine(item, donation));
                    return stop(Kind.SHOWN, "already on show");
                }
                continue;
            }
            if (carried <= 0 || !member) {
                if (!crate) {
                    if (carried <= 0 && member && inPack.getOrDefault(slot.heldId(), 0) > 0) {
                        // It is in the pack, not in the hand: nothing leaves a pack unless the donor holds it out.
                        donor.tell(Message.translation(LANG + "display.holdIt").param("item", item));
                        return stop(Kind.EMPTY, "the donor carries it but does not hold it");
                    }
                    Message line = Message.translation(LANG + (carried > 0 ? "display.membersOnly" : exhibit.hintLangKey() == null ? "display.emptyNoHint" : "display.empty")).param("item", item);
                    if (carried <= 0 && exhibit.hintLangKey() != null) {
                        line = line.param("hint", Message.translation(exhibit.hintLangKey()));
                    }
                    donor.tell(line);
                    return stop(carried > 0 ? Kind.REFUSED : Kind.EMPTY, carried > 0 ? "not a member" : "the donor does not hold it");
                }
                continue;
            }
            if (MuseumPolicy.check(museum, wing, slot.itemId(), carried) != MuseumPolicy.Refusal.NONE || !PENDING.add(pendingKey(townId, slot))) {
                if (!crate) {
                    donor.tell(Message.translation(LANG + "display.busy").param("item", item));
                    return stop(Kind.REFUSED, "someone else is placing it right now");
                }
                continue;
            }
            reserved.add(new Choice(slot, wing, new ItemStack[1]));
            if (!wings.contains(wing)) {
                wings.add(wing);
            }
        }
        if (crate && unplaceable > 0) {
            // Carried exhibits that have no display anywhere yet: say so rather than leave them unexplained.
            donor.tell(Message.translation(LANG + "crate.noDisplay").param("count", Integer.toString(unplaceable)));
        }
        if (reserved.isEmpty()) {
            if (!(crate && unplaceable > 0)) {
                donor.tell(Message.translation(LANG + "crate.nothing"));
            }
            return stop(Kind.NOTHING, "nothing carried that the Museum lacks and has a display for");
        }
        return new Decision(null, List.copyOf(reserved), wings);
    }

    private static Decision stop(Kind kind, String detail) {
        return new Decision(Result.of(kind, detail), List.of(), List.of());
    }

    /** Room thread. Takes the items; notes which reward steps would fit in the pack afterwards. */
    private static Taken take(Donor donor, Decision decision, boolean crate) {
        List<Choice> taken = new ArrayList<>();
        List<Choice> missed = new ArrayList<>();
        boolean here = donor.present();
        for (Choice choice : decision.reserved()) {
            String itemId = choice.spot().heldId();
            // The very stack that leaves the hand is kept: it is what the record saves and what goes back if the
            // record refuses, so a fish keeps its quality and a tool its wear (never a fresh stack of one).
            // D1: the Prep Desk takes from storage and backpack only.
            ItemStack given = !here ? null : crate ? donor.takeDeskStack(itemId) : donor.takeHeldStack(itemId);
            if (given != null) {
                choice.given()[0] = given;
                taken.add(choice);
            } else {
                missed.add(choice);
            }
        }
        if (!taken.isEmpty()) {
            // D6: the inventory changed; the donor's file is written now, before the record is.
            donor.saveNow();
        }
        Map<String, Boolean> fits = new HashMap<>();
        for (MuseumWing wing : decision.wings()) {
            for (MuseumWing.Reward reward : wing.rewards()) {
                fits.put(wing.id() + ":" + reward.paidStep(), here && donor.fits(MuseumService.stacksFor(reward)));
            }
        }
        return new Taken(taken, missed, fits);
    }

    /** Town thread. Writes the donations, marks reward steps paid, saves, releases every reservation. */
    private static Recorded record(World home, UUID townId, Donor donor, @Nullable MuseumPlanGenerator.Plan plan, Decision decision, Taken taken) {
        List<Choice> shown = new ArrayList<>();
        List<Choice> refused = new ArrayList<>(taken.taken());
        List<ItemStack> rewards = new ArrayList<>();
        List<MuseumWing> completed = new ArrayList<>();
        boolean waiting = false;
        Map<String, List<Integer>> paidNow = new LinkedHashMap<>();
        TownMuseum snapshot = null;
        List<String> sets = new ArrayList<>();
        // Rewards whose mark can never be opened again (a set paid by settle, the pocket Ledger's mark): if the donor
        // has left before the hand-over they are owed, never dropped (review fix).
        List<ItemStack> sticky = new ArrayList<>();
        // Rules 6 (m2-fix-give): the Curator's friendship is paid once, when the rewards are handed over (show), never
        // here: a donor who leaves before the hand-over has the steps reopened and is paid by Collect, once.
        int stepReputation = 0;
        int stickyReputation = 0;
        TownManager tm = null;
        TownRecord town = null;
        boolean saved = false;
        try {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            town = tm == null ? null : tm.getTown(townId);
            if (town == null || taken.taken().isEmpty()) {
                return new Recorded(shown, refused, rewards, false, completed, paidNow, null, sets);
            }
            Store<EntityStore> store = home.getEntityStore().getStore();
            long day = VillagerReputationService.currentGameEpochDay(store);
            MuseumWanted.noteHomeDay(townId, day);
            TownMuseum museum = town.getMuseum();
            // D5 (m2-fix-give): the Wanted piece of the week pays a bounty once per pick (gold coins and the Curator's
            // friendship, MuseumSettings) and doubles the friendship of any step or set this same placing reaches.
            int friendship = 1;
            for (Choice choice : taken.taken()) {
                ItemStack given = choice.given()[0];
                String text = given == null ? null : MuseumStacks.encode(given);
                if (MuseumPolicy.record(museum, choice.wing(), choice.spot().itemId(), donor.name(), donor.uuid().toString(), day, text)) {
                    PLACED.add(pendingKey(townId, choice.spot()));
                    shown.add(choice);
                    refused.remove(choice);
                    if (wantedClaim(townId, museum, choice.wing().id(), choice.spot().itemId(), day)) {
                        friendship = 2;
                        int gold = MuseumSettings.wantedBountyGold();
                        if (gold > 0) {
                            List<ItemStack> bounty = MuseumService.stacksFor(new MuseumWing.Reward(0, gold, 0, List.of()));
                            rewards.addAll(bounty);
                            // The claim is marked for good: the bounty is owed if the donor is gone, never reopened.
                            sticky.addAll(bounty);
                        }
                        stickyReputation += MuseumSettings.wantedBountyFriendship(choice.wing());
                        LOG.atInfo().log("Museum: %s placed the Wanted piece %s:%s in town %s: bounty %s gold coins and %s friendship",
                            donor.name(), choice.wing().id(), choice.spot().itemId(), townId, gold, MuseumSettings.wantedBountyFriendship(choice.wing()));
                    }
                }
            }
            for (MuseumWing wing : decision.wings()) {
                TownMuseum.WingState state = museum.wing(wing.id());
                if (MuseumPolicy.complete(museum, wing) && !state.completed()) {
                    state.markCompleted();
                    completed.add(wing);
                    Map<String, String> params = new LinkedHashMap<>();
                    params.put("donor", donor.name());
                    params.put("_locationKey", wing.nameLangKey());
                    TownLogService.appendEntry(town, new TownLogEntry(day, MuseumService.KEY_WING_LOG, params));
                }
                for (MuseumWing.Reward reward : MuseumPolicy.dueRewards(museum, wing)) {
                    if (!Boolean.TRUE.equals(taken.rewardFits().get(wing.id() + ":" + reward.paidStep()))) {
                        waiting = true;
                        continue;
                    }
                    if (!MuseumService.rewardItemsExist(reward)) {
                        // An item of this step is not in the game here (its pack is off): the step waits, unpaid.
                        waiting = true;
                        continue;
                    }
                    // Marked before it is handed over: a step is never paid twice.
                    state.markPaid(reward.paidStep());
                    paidNow.computeIfAbsent(wing.id(), ignored -> new ArrayList<>()).add(reward.paidStep());
                    rewards.addAll(MuseumService.stacksFor(reward));
                    stepReputation += reward.curatorReputation() * friendship;
                }
            }
            if (plan != null && !shown.isEmpty()) {
                // Sticky stages and finished sets are settled on the live record, right before the picture the shows
                // work from is taken. A set that became complete now was marked paid there: its reward is paid here.
                MuseumFixtures.Settled settled;
                try {
                    settled = MuseumFixtures.settle(townId, museum, plan, donor.uuid());
                } catch (RuntimeException e) {
                    // Review fix: another role's step must never stop the donation from being saved below. A settle
                    // that threw part way may already have marked a set paid whose reward is then not handed out
                    // here; that is m2-setpieces' to keep atomic, and is logged.
                    LOG.atWarning().withCause(e).log("Museum: settling town %s after a placing failed; the placing is saved", townId);
                    settled = null;
                }
                for (String key : settled == null ? List.<String>of() : settled.setsCompleted()) {
                    int cut = key.indexOf(':');
                    MuseumWing wing = cut <= 0 ? null : MuseumCatalog.current().wing(key.substring(0, cut));
                    MuseumWing.ExhibitSet set = wing == null ? null : wing.set(key.substring(cut + 1));
                    sets.add(key);
                    MuseumWing.SetReward reward = set == null ? null : set.reward();
                    if (reward == null) {
                        continue;
                    }
                    List<ItemStack> setStacks = MuseumService.stacksFor(new MuseumWing.Reward(0, reward.goldCoins(), 0, reward.items()));
                    rewards.addAll(setStacks);
                    sticky.addAll(setStacks);
                    // Rules 5: the set is marked paid for good; an item of its reward this server lacks is owed in the
                    // record by its id (the Door hands it over once the item exists again), never dropped.
                    oweMissingSetItems(town, donor.uuid(), key, reward);
                    stickyReputation += reward.curatorReputation() * friendship;
                }
            }
            if (!shown.isEmpty() && !museum.hasStage(POCKET_LEDGER_MARK) && Item.getAssetMap().getAsset(POCKET_LEDGER) != null && paidAnyStep(museum)) {
                // The pocket Collector's Ledger: once per town, with the first reward step it is paid in any wing; a
                // town that was paid steps before Museum 2 gets it with its next placing (contract 4.6).
                museum.raiseStage(POCKET_LEDGER_MARK, 1);
                ItemStack ledger = new ItemStack(POCKET_LEDGER, 1);
                rewards.add(ledger);
                sticky.add(ledger);
            }
            // D6: the donor's file was written right after the take (room thread); now the record, at the next home tick
            // once that write is on disk.
            MuseumSaves.townNow(tm, town);
            saved = true;
            if (!shown.isEmpty()) {
                List<String> keys = new ArrayList<>();
                for (Choice choice : shown) {
                    keys.add(choice.spot().key());
                }
                // The kill tests time their hard stop from this line.
                LOG.atInfo().log("Museum placing recorded: %s placed %s in town %s (player file asked first, record save asked now)", donor.name(), keys, townId);
            }
            snapshot = museum.snapshot();
            for (Choice choice : shown) {
                CuriosityEvents.post(CuriosityEvents.MUSEUM_DONATED, townId, donor.uuid(), Map.of(
                    "wingId", choice.wing().id(),
                    "itemId", choice.spot().itemId(),
                    "donated", Integer.toString(MuseumPolicy.donatedCount(museum, choice.wing())),
                    "total", Integer.toString(choice.wing().exhibits().size())));
            }
            for (MuseumWing wing : completed) {
                CuriosityEvents.post(CuriosityEvents.MUSEUM_WING_COMPLETED, townId, donor.uuid(), Map.of("wingId", wing.id()));
            }
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum donation could not be fully recorded in town %s", townId);
        } finally {
            if (!saved && !shown.isEmpty() && tm != null && town != null) {
                // Saves 8 (m2-fix-give): the live record already holds the exhibit; whatever threw, it is saved.
                try {
                    MuseumSaves.townNow(tm, town);
                } catch (RuntimeException e) {
                    LOG.atSevere().withCause(e).log("Museum: town %s could not be marked for saving after a placing", townId);
                }
            }
            release(townId, decision.reserved());
        }
        return new Recorded(shown, refused, rewards, waiting, completed, paidNow, snapshot, sets, sticky, stepReputation, stickyReputation);
    }

    /** Home thread. Rules 5: the items of a set reward this server lacks are owed by id in the record, never dropped. */
    private static void oweMissingSetItems(TownRecord town, UUID donor, String setKey, MuseumWing.SetReward reward) {
        for (MuseumWing.RewardItem item : reward.items()) {
            if (Item.getAssetMap().getAsset(item.itemId()) != null || item.count() <= 0) {
                continue;
            }
            String text = null;
            try {
                text = MuseumStacks.encode(new ItemStack(item.itemId(), item.count()));
            } catch (RuntimeException unwritable) {
                text = null;
            }
            if (text == null) {
                LOG.atWarning().log("Museum: set %s rewards %s x%s, which this server lacks and cannot write down; it is not paid", setKey, item.itemId(), item.count());
                continue;
            }
            town.getMuseum().owe(donor.toString(), text);
            LOG.atInfo().log("Museum: set %s rewards %s x%s, which this server lacks: owed in the town record", setKey, item.itemId(), item.count());
        }
    }

    /** Town thread. The Wanted claim (m2-extras); a failure there costs the bonus, never the placing (review fix). */
    private static boolean wantedClaim(UUID townId, TownMuseum museum, String wingId, String itemId, long day) {
        try {
            return MuseumWanted.claim(townId, museum, wingId, itemId, day);
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum: the Wanted claim of %s:%s in town %s failed; no bonus", wingId, itemId, townId);
            return false;
        }
    }

    /**
     * Any thread. The sections of the plan seats just filled are woken before anything is stood up there. The Prep
     * Desk fills seats in rooms the donor is not standing in; an entity spawned into a section that is asleep is not
     * seen by the next scan (the check of this role saw eleven such twins after a restart).
     */
    private static CompletableFuture<Void> wakeSeats(World room, Recorded recorded) {
        List<int[]> cells = new ArrayList<>();
        for (Choice choice : recorded.shown()) {
            MuseumSeat seat = choice.spot().seat();
            if (seat != null) {
                cells.add(new int[] {(int) Math.floor(seat.x()), (int) Math.floor(seat.y()), (int) Math.floor(seat.z())});
            }
        }
        if (cells.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        // Review fix: bounded. The hand-over (refused items, rewards) runs after this; a section load that never
        // answers (a world shutting down) must not hold them back for ever.
        return MuseumDisplayService.wake(room, cells)
            .completeOnTimeout(null, 5, java.util.concurrent.TimeUnit.SECONDS)
            .exceptionally(error -> {
                LOG.atWarning().withCause(error).log("Museum: the sections of %s seats could not be woken before the placing was shown", cells.size());
                return null;
            });
    }

    private static boolean paidAnyStep(TownMuseum museum) {
        for (TownMuseum.WingState state : museum.wings().values()) {
            if (state != null && !state.paidSteps().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Any thread. Stacks a player is owed and could not be handed (they left the galleries before the hand-over) are
     * written into the town record ({@code TownMuseum.owed}, saved with the town), so they outlive a restart; the
     * Door hands them over at the player's next visit (m2-life). A stack the engine cannot write as text, or a town
     * whose world takes no work, keeps the old in-memory list for this server run.
     */
    static CompletableFuture<Integer> owe(@Nonnull World home, @Nonnull UUID townId, @Nonnull UUID player, @Nonnull List<ItemStack> given) {
        // m2-play-code: the Curator's copy of a read note is never owed (it would make a note out of nothing).
        List<ItemStack> stacks = MuseumStacks.withoutCopies(given);
        List<String> saved = new ArrayList<>();
        List<ItemStack> savable = new ArrayList<>();
        List<ItemStack> unsaved = new ArrayList<>();
        for (ItemStack stack : stacks) {
            String text = ItemStack.isEmpty(stack) ? null : MuseumStacks.encode(stack);
            if (text != null) {
                saved.add(text);
                savable.add(stack);
            } else if (!ItemStack.isEmpty(stack)) {
                unsaved.add(stack);
            }
        }
        if (!unsaved.isEmpty()) {
            oweInMemory(player, unsaved);
        }
        if (saved.isEmpty()) {
            return CompletableFuture.completedFuture(0);
        }
        try {
            return CompletableFuture.supplyAsync(() -> {
                AetherhavenPlugin plugin = AetherhavenPlugin.get();
                TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = tm == null ? null : tm.getTown(townId);
                if (town == null) {
                    oweInMemory(player, savable);
                    return 0;
                }
                for (String text : saved) {
                    town.getMuseum().owe(player.toString(), text);
                }
                // D6: owed stacks are saved at once (after any player file written just before).
                MuseumSaves.townNow(tm, town);
                return saved.size();
            }, home);
        } catch (RuntimeException refused) {
            oweInMemory(player, savable);
            return CompletableFuture.completedFuture(0);
        }
    }

    private static void oweInMemory(UUID player, List<ItemStack> given) {
        List<ItemStack> stacks = MuseumStacks.withoutCopies(given);
        if (stacks.isEmpty()) {
            return;
        }
        OWED.merge(player, new ArrayList<>(stacks), (old, more) -> {
            old.addAll(more);
            return old;
        });
    }

    /**
     * Room thread. The donor left the room before the end: nothing is dropped on a floor. Reward steps marked paid
     * a moment ago are opened again in the town's own world (they wait in the ledger), and items to hand back are
     * kept for the donor's next Use.
     */
    private static void donorLeft(World home, UUID townId, Donor donor, List<ItemStack> refusedBack, Recorded recorded) {
        // Review fix: a set's reward and the pocket Ledger are marked for good (settle and the stage never move back),
        // so they are owed like the refused items; before this they were dropped when the donor had left.
        List<ItemStack> back = new ArrayList<>(refusedBack);
        back.addAll(recorded.stickyRewards());
        if (!back.isEmpty()) {
            owe(home, townId, donor.uuid(), back);
            LOG.atWarning().log("Museum: %s left before %s items could be handed back; they are kept in the town record for their next visit", donor.name(), back.size());
        }
        // Rules 6: the steps are opened again below and pay their friendship when collected; what is marked for good
        // (sets, a Wanted bounty) pays its friendship now, the only time it can.
        payReputation(home, townId, donor.uuid(), recorded.stickyReputation());
        if (recorded.paidNow().isEmpty()) {
            return;
        }
        try {
            home.execute(() -> {
                AetherhavenPlugin plugin = AetherhavenPlugin.get();
                TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = tm == null ? null : tm.getTown(townId);
                if (town == null) {
                    return;
                }
                for (Map.Entry<String, List<Integer>> wing : recorded.paidNow().entrySet()) {
                    town.getMuseum().wing(wing.getKey()).paidSteps().removeAll(wing.getValue());
                }
                tm.updateTown(town);
                LOG.atInfo().log("Museum: %s left before a reward could be handed over; the steps %s wait in the ledger of town %s", donor.name(), recorded.paidNow(), townId);
            });
        } catch (RuntimeException refused) {
            LOG.atWarning().withCause(refused).log("Museum: reward steps %s of town %s stay marked paid; its world takes no work", recorded.paidNow(), townId);
        }
    }

    /** Any thread. The Curator's friendship, paid on the town's home thread (a town without a Curator skips it). */
    private static void payReputation(World home, UUID townId, UUID player, int amount) {
        if (amount <= 0) {
            return;
        }
        try {
            home.execute(() -> {
                AetherhavenPlugin plugin = AetherhavenPlugin.get();
                TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = tm == null ? null : tm.getTown(townId);
                if (town != null) {
                    MuseumService.curatorReputation(home, tm, town, player, amount);
                }
            });
        } catch (RuntimeException refused) {
            LOG.atWarning().withCause(refused).log("Museum: %s Curator friendship for town %s not paid; its world takes no work", amount, townId);
        }
    }

    /** Room thread. Hands back what the record refused, gives rewards, stands the exhibits up, tells the donor. */
    private static Result show(
        World room, World home, UUID townId, Donor donor, @Nullable MuseumPlanGenerator.Plan plan, Recorded recorded, boolean crate,
        java.util.concurrent.atomic.AtomicBoolean settled
    ) {
        Vector3d fallback = null;
        List<ItemStack> back = new ArrayList<>();
        for (Choice choice : recorded.refused()) {
            // The same stack object that left the hand goes back (DESIGN 4.4), never a fresh stack of one.
            ItemStack given = choice.given()[0];
            back.add(given != null ? given : new ItemStack(choice.spot().heldId(), 1));
            fallback = point(choice.spot());
        }
        List<String> donated = new ArrayList<>();
        for (Choice choice : recorded.shown()) {
            donated.add(choice.spot().itemId());
            fallback = fallback == null ? point(choice.spot()) : fallback;
        }
        if (fallback == null) {
            settled.set(true);
            donor.tell(Message.translation(LANG + "display.notHeld"));
            return Result.of(Kind.REFUSED, "the item left the pack before it could be taken");
        }
        // From here the hand-over runs exactly once; a failure after this line owes nothing again.
        settled.set(true);
        if (!donor.present()) {
            donorLeft(home, townId, donor, back, recorded);
        } else {
            // Rules 11 (m2-fix-give): what does not fit is owed in the town record (the Door hands it over), never
            // dropped on the gallery floor of a world that sleeps after the visit.
            List<ItemStack> overflow = new ArrayList<>();
            boolean backDone = false;
            try {
                if (!back.isEmpty()) {
                    overflow.addAll(donor.giveFitting(back));
                }
                backDone = true;
                if (!recorded.rewards().isEmpty()) {
                    overflow.addAll(donor.giveFitting(recorded.rewards()));
                }
            } catch (RuntimeException e) {
                // Rules 7: the hand-over itself threw. What was not handed over is owed (the refused stacks, the
                // rewards marked for good) and the steps marked a moment ago wait in the Ledger, as for a donor who left.
                LOG.atWarning().withCause(e).log("Museum: the hand-over to %s in town %s failed; what was not handed over is owed", donor.name(), townId);
                donorLeft(home, townId, donor, backDone ? List.of() : back, recorded);
                if (!overflow.isEmpty()) {
                    owe(home, townId, donor.uuid(), overflow);
                }
                return Result.of(Kind.REFUSED, "the hand-over failed; owed: " + e);
            }
            if (!back.isEmpty() || !recorded.rewards().isEmpty()) {
                // D6: the inventory changed again; the file first, then the record that owes the rest.
                donor.saveNow();
            }
            if (!overflow.isEmpty()) {
                owe(home, townId, donor.uuid(), overflow);
                donor.tell(Message.translation(GIVE + "owedAtDoor").param("count", Integer.toString(overflow.size())));
                LOG.atInfo().log("Museum: %s stacks for %s did not fit and are owed in town %s (handed over at the Door)", overflow.size(), donor.name(), townId);
            }
            // Rules 6: the friendship of the steps and sets paid now, and of a bounty, once, with the hand-over.
            payReputation(home, townId, donor.uuid(), recorded.stepReputation() + recorded.stickyReputation());
        }
        // Only the places just filled are touched; nothing else in the room is spawned or removed here.
        List<MuseumInteriorLayout.Slot> slots = new ArrayList<>();
        List<MuseumSeat> seats = new ArrayList<>();
        for (Choice choice : recorded.shown()) {
            if (choice.spot().seat() != null) {
                seats.add(choice.spot().seat());
            } else if (choice.spot().slot() != null) {
                slots.add(choice.spot().slot());
            }
        }
        if (!slots.isEmpty()) {
            MuseumDisplayService.reconcileNow(room, slots, slot -> true, false);
            Store<EntityStore> store = room.getEntityStore().getStore();
            for (MuseumInteriorLayout.Slot slot : slots) {
                try {
                    ParticleUtil.spawnParticleEffect(SPARKLE, new Vector3d(slot.pointX(), slot.pointY() + 0.2, slot.pointZ()), store);
                } catch (RuntimeException noSparkle) {
                    LOG.atFine().log("Museum sparkle %s is not in this game", SPARKLE);
                }
            }
        }
        if (!seats.isEmpty() && plan != null && recorded.snapshot() != null) {
            // Museum 2: each seat's own way stands the exhibit up and plays its placing effect; stage and block
            // states and the set pieces change in the same pass (MuseumShows.reconcile with the placed seat).
            List<int[]> boxes = recorded.snapshot().builtInteriorBounds();
            for (MuseumSeat seat : seats) {
                try {
                    com.hexvane.aetherhaven.museum.show.MuseumShow.Context placing =
                        new com.hexvane.aetherhaven.museum.show.MuseumShow.Context(townId, room, plan, recorded.snapshot(), boxes, seat);
                    MuseumShows.reconcile(placing);
                    MuseumDisplayService.placingEffectAfter(placing, seat);
                } catch (RuntimeException e) {
                    // The record holds the gift; the next wake's reconcile stands it up.
                    LOG.atWarning().withCause(e).log("Museum: %s was recorded but could not be shown now", seat.key());
                }
                if (seat.key() != null) {
                    MuseumGlint.mark(townId, seat.key());
                }
            }
        }
        if (!slots.isEmpty() || !seats.isEmpty()) {
            donor.cheer();
            // The fossil on the dais and the wing banners follow the collection: let them catch up.
            MuseumFixtures.afterDonation(room, recorded.completed());
        }
        if (donated.isEmpty()) {
            donor.tell(Message.translation(LANG + "display.busy").param("item", Message.translation(itemNameKey(recorded.refused().getFirst().spot().itemId()))));
            return new Result(Kind.REFUSED, List.of(), "the town record refused it; the item was handed back");
        }
        String suffix = !recorded.rewards().isEmpty() ? "Reward" : recorded.rewardWaiting() ? "RewardWaits" : "";
        if (crate) {
            boolean reported = false;
            if (plan != null) {
                // The Prep Desk's own page (m2-screens); until it opens one, the chat line below stays.
                List<MuseumPrepReportPage.Placed> placed = new ArrayList<>();
                for (Choice choice : recorded.shown()) {
                    MuseumSeat seat = choice.spot().seat();
                    String set = seat == null || seat.setId() == null || !recorded.sets().contains(seat.wingId() + ":" + seat.setId()) ? null : seat.setId();
                    placed.add(new MuseumPrepReportPage.Placed(seat == null ? "" : seat.roomId(), choice.wing().id(), choice.spot().itemId(), set));
                }
                List<MuseumPrepReportPage.Refused> refused = new ArrayList<>();
                for (Choice choice : recorded.refused()) {
                    refused.add(new MuseumPrepReportPage.Refused(choice.spot().itemId(), LANG + "display.busy"));
                }
                reported = donor.prepReport(townId, new MuseumPrepReportPage.Report(placed, refused));
            }
            if (!reported) {
                donor.tell(Message.translation(LANG + "crate.summary" + suffix).param("count", Integer.toString(donated.size())));
            }
        } else {
            String line = donor instanceof CopyDonor ? "display.copied" : "display.donated";
            donor.tell(Message.translation(LANG + line + suffix).param("item", Message.translation(itemNameKey(donated.getFirst()))));
        }
        for (String key : recorded.sets()) {
            int cut = key.indexOf(':');
            MuseumWing wing = cut <= 0 ? null : MuseumCatalog.current().wing(key.substring(0, cut));
            MuseumWing.ExhibitSet set = wing == null ? null : wing.set(key.substring(cut + 1));
            if (set != null && set.nameLangKey() != null) {
                donor.tell(Message.translation(MOUNTS + "setCompleted").param("set", Message.translation(set.nameLangKey())));
            }
        }
        for (MuseumWing wing : recorded.completed()) {
            donor.tell(Message.translation(LANG + "chat.wingCompleted").param("wing", Message.translation(wing.nameLangKey())));
        }
        return new Result(Kind.DONATED, List.copyOf(donated), donated.size() + " on show");
    }

    private static Message filledLine(Message item, @Nullable TownMuseum.Donation donation) {
        if (donation == null || donation.donor().isBlank()) {
            return Message.translation(LANG + "display.filledUnknown").param("item", item);
        }
        if (donation.day() == null) {
            return Message.translation(LANG + "display.filledNoDay").param("item", item).param("donor", donation.donor());
        }
        return Message.translation(LANG + "display.filled").param("item", item).param("donor", donation.donor())
            .param("date", AetherhavenCalendar.formatDateFromEpochDay(donation.day()));
    }

    /**
     * Takes the two-player reservation of DESIGN 4.4 ({@code MuseumSeat.reservationKey}, {@code townId:wing:itemId}) on
     * the town thread. True when it was free and is now held; the caller must {@link #release(String)} it. A placing
     * and a take-back (m2-extras) share these keys, so the two can never cross on one exhibit.
     */
    public static boolean reserve(@Nonnull String reservationKey) {
        return PENDING.add(reservationKey);
    }

    /** Gives back a reservation taken with {@link #reserve}. */
    public static void release(@Nonnull String reservationKey) {
        PENDING.remove(reservationKey);
    }

    private static void release(UUID townId, List<Choice> reserved) {
        for (Choice choice : reserved) {
            PENDING.remove(pendingKey(townId, choice.spot()));
        }
    }

    /** The reservation key of DESIGN 4.4, {@code townId:wing:itemId}: the same text as {@code MuseumSeat.reservationKey}. */
    private static String pendingKey(UUID townId, Spot spot) {
        return MuseumSeat.reservationKey(townId, spot.wingId(), spot.itemId());
    }

    private static Vector3d point(Spot spot) {
        return new Vector3d(spot.x(), spot.y(), spot.z());
    }

    /** The translation key of an item's name, as the game derives it. */
    @Nonnull
    static String itemNameKey(@Nonnull String itemId) {
        var item = com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(itemId);
        return item == null ? itemId : item.getTranslationKey();
    }

    // ------------------------------------------------------------------------------------------------ donors

    /** A player standing in the room. */
    public static final class PlayerDonor implements Donor {
        private final Ref<EntityStore> ref;
        private final PlayerRef playerRef;

        @Nullable
        private final ItemContainer handContainer;
        private final short handSlot;

        /** A donor whose hand is not known (the in-server check's command): the whole pack counts as held. */
        public PlayerDonor(@Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef) {
            this(ref, playerRef, null, (short) -1);
        }

        /** A player who pressed Use: {@code handContainer} and {@code handSlot} are where the item in their hand is. */
        public PlayerDonor(@Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef, @Nullable ItemContainer handContainer, short handSlot) {
            this.ref = ref;
            this.playerRef = playerRef;
            this.handContainer = handContainer;
            this.handSlot = handSlot;
        }

        @Override
        public int held(@Nonnull String itemId) {
            if (handContainer == null) {
                return handSlot == -2 ? 0 : count(itemId);
            }
            if (!ref.isValid() || handSlot < 0 || handSlot >= handContainer.getCapacity()) {
                return 0;
            }
            ItemStack stack = handContainer.getItemStack(handSlot);
            return ItemStack.isEmpty(stack) || !itemId.equals(stack.getItemId()) ? 0 : stack.getQuantity();
        }

        @Override
        public boolean takeHeld(@Nonnull String itemId) {
            if (handContainer == null) {
                return handSlot != -2 && takeOne(itemId);
            }
            return takeHeldStack(itemId) != null;
        }

        @Nullable
        @Override
        public String heldItemId() {
            if (handContainer == null || !ref.isValid() || handSlot < 0 || handSlot >= handContainer.getCapacity()) {
                return null;
            }
            ItemStack stack = handContainer.getItemStack(handSlot);
            return ItemStack.isEmpty(stack) ? null : stack.getItemId();
        }

        @Nullable
        @Override
        public ItemStack takeHeldStack(@Nonnull String itemId) {
            if (handContainer == null) {
                return handSlot != -2 ? takeOneStack(itemId) : null;
            }
            // Read again: the hand may have changed since the Use was pressed.
            if (held(itemId) <= 0) {
                return null;
            }
            ItemStack before = handContainer.getItemStack(handSlot);
            var taken = handContainer.removeItemStackFromSlot(handSlot, 1);
            return taken.succeeded() ? oneOf(taken.getOutput(), before) : null;
        }

        @Nullable
        @Override
        public ItemStack takeOneStack(@Nonnull String itemId) {
            ItemContainer pack = pack();
            return pack == null ? null : MuseumDonations.takeOneStack(pack, itemId);
        }

        @Nonnull
        @Override
        public Set<String> notesRead() {
            return MuseumNotesRead.of(ref);
        }

        @Override
        public boolean placard(@Nonnull UUID townId, @Nonnull String roomId, @Nullable String mountId, @Nullable String habitatId) {
            if (!ref.isValid()) {
                return false;
            }
            if (mountId != null) {
                return MuseumPlacardPage.openMount(ref, ref.getStore(), playerRef, townId, roomId, mountId);
            }
            return habitatId != null && MuseumPlacardPage.openHabitat(ref, ref.getStore(), playerRef, townId, roomId, habitatId);
        }

        @Override
        public boolean prepReport(@Nonnull UUID townId, @Nonnull MuseumPrepReportPage.Report report) {
            return ref.isValid() && MuseumPrepReportPage.open(ref, ref.getStore(), playerRef, townId, report);
        }

        @Nullable
        private ItemContainer pack() {
            return ref.isValid() ? InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.EVERYTHING) : null;
        }

        /** D1: what the Prep Desk may count and take: storage and backpack, never armour, utility or the hotbar. */
        @Nullable
        private ItemContainer desk() {
            return ref.isValid()
                ? InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.Storage.getComponentType(), InventoryComponent.Backpack.getComponentType())
                : null;
        }

        /** Where stacks handed to the player go: the hotbar, storage and backpack (never into armour or utility slots). */
        @Nullable
        private ItemContainer receiving() {
            return ref.isValid() ? InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK) : null;
        }

        @Override
        public int deskCount(@Nonnull String itemId) {
            ItemContainer desk = desk();
            return desk == null ? 0 : InventoryMaterials.count(desk, itemId);
        }

        @Nullable
        @Override
        public ItemStack takeDeskStack(@Nonnull String itemId) {
            ItemContainer desk = desk();
            return desk == null ? null : MuseumDonations.takeOneStack(desk, itemId);
        }

        @Override
        public void saveNow() {
            MuseumSaves.playerNow(ref);
        }

        @Nonnull
        @Override
        public List<ItemStack> giveFitting(@Nonnull List<ItemStack> stacks) {
            ItemContainer to = receiving();
            return to == null ? new ArrayList<>(stacks) : addAll(to, stacks);
        }

        @Nonnull
        @Override
        public UUID uuid() {
            return playerRef.getUuid();
        }

        @Nonnull
        @Override
        public String name() {
            return playerRef.getUsername() == null ? "" : playerRef.getUsername();
        }

        @Override
        public boolean present() {
            return ref.isValid();
        }

        @Override
        public int count(@Nonnull String itemId) {
            ItemContainer pack = pack();
            return pack == null ? 0 : InventoryMaterials.count(pack, itemId);
        }

        @Override
        public boolean takeOne(@Nonnull String itemId) {
            ItemContainer pack = pack();
            return pack != null && MuseumDonations.takeOne(pack, itemId);
        }

        @Override
        public boolean fits(@Nonnull List<ItemStack> stacks) {
            ItemContainer pack = receiving();
            if (pack == null) {
                return false;
            }
            for (ItemStack stack : stacks) {
                if (!pack.canAddItemStack(stack)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public void give(@Nonnull List<ItemStack> stacks, @Nonnull World room, @Nonnull Vector3d fallback) {
            ItemContainer pack = receiving();
            List<ItemStack> overflow = pack == null ? new ArrayList<>(stacks) : addAll(pack, stacks);
            if (overflow.isEmpty()) {
                return;
            }
            Vector3d at = fallback;
            Store<EntityStore> store = room.getEntityStore().getStore();
            if (ref.isValid()) {
                TransformComponent transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                if (transform != null) {
                    at = new Vector3d(transform.getPosition());
                    store = ref.getStore();
                }
            }
            if (!ShopSpotItemDelivery.dropOnGround(store, overflow, at)) {
                LOG.atWarning().log("Museum: %s stacks for %s did not fit and could not be dropped", overflow.size(), name());
            }
        }

        @Override
        public void tell(@Nonnull Message message) {
            playerRef.sendMessage(message);
        }

        @Override
        public void cheer() {
            if (ref.isValid()) {
                UiSoundEffects.play2dUi(ref, ref.getStore(), AetherhavenConstants.EVENT_TITLE_SHORT_SUCCESS_SOUND_ID);
            }
        }
    }

    /** A pack with nobody attached: the in-server check donates through the same handler with this. */
    /**
     * m2-play-code. A member lodging a lore note they have READ (Gibson: the notes cannot be picked up where they lie,
     * in instances where breaking is off). The note counts as held, once; taking it makes the Curator's copy
     * ({@link MuseumStacks#curatorCopy}) and changes no inventory. Everything else is the member's own donor; a copy
     * handed back on a refusal or owed is dropped silently, so no note is ever made out of nothing.
     */
    static final class CopyDonor implements Donor {
        private final Donor inner;
        private final String noteId;
        private boolean taken;

        CopyDonor(@Nonnull Donor inner, @Nonnull String noteId) {
            this.inner = inner;
            this.noteId = noteId;
        }

        @Nonnull @Override public UUID uuid() { return inner.uuid(); }
        @Nonnull @Override public String name() { return inner.name(); }
        @Override public boolean present() { return inner.present(); }
        @Override public int count(@Nonnull String itemId) { return noteId.equals(itemId) && !taken ? 1 : 0; }
        @Override public boolean takeOne(@Nonnull String itemId) { return takeHeldStack(itemId) != null; }
        @Override public int held(@Nonnull String itemId) { return count(itemId); }
        @Override public boolean takeHeld(@Nonnull String itemId) { return takeHeldStack(itemId) != null; }
        @Nullable @Override public String heldItemId() { return null; }

        @Nullable
        @Override
        public ItemStack takeHeldStack(@Nonnull String itemId) {
            if (!noteId.equals(itemId) || taken) {
                return null;
            }
            taken = true;
            return MuseumStacks.curatorCopy(itemId);
        }

        @Nullable @Override public ItemStack takeOneStack(@Nonnull String itemId) { return null; }
        @Override public int deskCount(@Nonnull String itemId) { return 0; }
        @Nullable @Override public ItemStack takeDeskStack(@Nonnull String itemId) { return null; }
        @Override public boolean placard(@Nonnull UUID townId, @Nonnull String roomId, @Nullable String mountId, @Nullable String habitatId) {
            return inner.placard(townId, roomId, mountId, habitatId);
        }
        @Override public boolean fits(@Nonnull List<ItemStack> stacks) { return inner.fits(MuseumStacks.withoutCopies(stacks)); }

        @Override
        public void give(@Nonnull List<ItemStack> stacks, @Nonnull World room, @Nonnull Vector3d fallback) {
            List<ItemStack> real = MuseumStacks.withoutCopies(stacks);
            if (!real.isEmpty()) {
                inner.give(real, room, fallback);
            }
        }

        @Nonnull
        @Override
        public List<ItemStack> giveFitting(@Nonnull List<ItemStack> stacks) {
            List<ItemStack> real = MuseumStacks.withoutCopies(stacks);
            return real.isEmpty() ? new ArrayList<>() : inner.giveFitting(real);
        }

        @Override public void saveNow() { inner.saveNow(); }
        @Override public void tell(@Nonnull Message message) { inner.tell(message); }
        @Override public void cheer() { inner.cheer(); }
        @Nonnull @Override public Set<String> notesRead() { return inner.notesRead(); }
    }

    public static final class PackDonor implements Donor {
        private final UUID uuid;
        private final String name;
        private final ItemContainer pack;
        public final List<Message> told = new ArrayList<>();
        /** The item this donor holds in the hand; null for an empty hand. The rest of the pack is only carried. */
        @Nullable
        private volatile String inHand;

        public PackDonor(@Nonnull UUID uuid, @Nonnull String name, @Nonnull ItemContainer pack) {
            this.uuid = uuid;
            this.name = name;
            this.pack = pack;
        }

        /** Takes this item into the hand (null empties the hand). */
        @Nonnull
        public PackDonor hold(@Nullable String itemId) {
            inHand = itemId;
            return this;
        }

        @Override
        public int held(@Nonnull String itemId) {
            return itemId.equals(inHand) ? count(itemId) : 0;
        }

        @Override
        public boolean takeHeld(@Nonnull String itemId) {
            return itemId.equals(inHand) && takeOne(itemId);
        }

        @Nullable
        @Override
        public String heldItemId() {
            String held = inHand;
            return held != null && count(held) > 0 ? held : null;
        }

        @Nullable
        @Override
        public ItemStack takeHeldStack(@Nonnull String itemId) {
            return itemId.equals(inHand) ? MuseumDonations.takeOneStack(pack, itemId) : null;
        }

        @Nullable
        @Override
        public ItemStack takeOneStack(@Nonnull String itemId) {
            return MuseumDonations.takeOneStack(pack, itemId);
        }

        @Nonnull
        @Override
        public UUID uuid() {
            return uuid;
        }

        @Nonnull
        @Override
        public String name() {
            return name;
        }

        @Override
        public boolean present() {
            return true;
        }

        @Override
        public int count(@Nonnull String itemId) {
            return InventoryMaterials.count(pack, itemId);
        }

        @Override
        public boolean takeOne(@Nonnull String itemId) {
            return MuseumDonations.takeOne(pack, itemId);
        }

        @Override
        public boolean fits(@Nonnull List<ItemStack> stacks) {
            for (ItemStack stack : stacks) {
                if (!pack.canAddItemStack(stack)) {
                    return false;
                }
            }
            return true;
        }

        @Nonnull
        @Override
        public List<ItemStack> giveFitting(@Nonnull List<ItemStack> stacks) {
            return addAll(pack, stacks);
        }

        @Override
        public void give(@Nonnull List<ItemStack> stacks, @Nonnull World room, @Nonnull Vector3d fallback) {
            List<ItemStack> overflow = addAll(pack, stacks);
            if (!overflow.isEmpty()) {
                ShopSpotItemDelivery.dropOnGround(room.getEntityStore().getStore(), overflow, fallback);
            }
        }

        @Override
        public synchronized void tell(@Nonnull Message message) {
            told.add(message);
        }
    }

    private static boolean takeOne(ItemContainer pack, String itemId) {
        return takeOneStack(pack, itemId) != null;
    }

    /** Takes one of the item out of a container and returns the stack that left it, or null. */
    @Nullable
    private static ItemStack takeOneStack(ItemContainer pack, String itemId) {
        for (short slot = 0; slot < pack.getCapacity(); slot++) {
            ItemStack stack = pack.getItemStack(slot);
            if (ItemStack.isEmpty(stack) || !itemId.equals(stack.getItemId())) {
                continue;
            }
            var taken = pack.removeItemStackFromSlot(slot, 1);
            if (taken.succeeded()) {
                return oneOf(taken.getOutput(), stack);
            }
        }
        return null;
    }

    /**
     * The one item a removal took: the transaction's own output (the engine's stack, with its metadata and wear) when
     * it is one item, else one of what stood in the slot before. Never a stack made from the id alone.
     */
    private static ItemStack oneOf(@Nullable ItemStack output, ItemStack before) {
        if (!ItemStack.isEmpty(output)) {
            return output.getQuantity() == 1 ? output : output.withQuantity(1);
        }
        return before.getQuantity() == 1 ? before : before.withQuantity(1);
    }

    private static List<ItemStack> addAll(ItemContainer pack, List<ItemStack> stacks) {
        List<ItemStack> overflow = new ArrayList<>();
        for (ItemStack stack : stacks) {
            var added = pack.addItemStack(stack);
            if (!added.succeeded()) {
                overflow.add(stack);
            } else if (!ItemStack.isEmpty(added.getRemainder())) {
                overflow.add(added.getRemainder());
            }
        }
        return overflow;
    }
}
