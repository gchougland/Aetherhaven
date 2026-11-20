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
    private static final String LANG = MuseumService.LANG;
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

        boolean fits(@Nonnull List<ItemStack> stacks);

        /** Puts the stacks in the pack; whatever does not fit lands at the donor's feet (or at {@code fallback}). */
        void give(@Nonnull List<ItemStack> stacks, @Nonnull World room, @Nonnull Vector3d fallback);

        /** Any thread. */
        void tell(@Nonnull Message message);

        /** A sound for the donor when an exhibit goes on show. */
        default void cheer() {}
    }

    public enum Kind { DONATED, SHOWN, EMPTY, REFUSED, NOT_A_DISPLAY, NOTHING }

    /** What a Use did. {@code donated} lists the item ids now on show because of it. */
    public record Result(@Nonnull Kind kind, @Nonnull List<String> donated, @Nonnull String detail) {
        static Result of(Kind kind, String detail) {
            return new Result(kind, List.of(), detail);
        }
    }

    // ------------------------------------------------------------------------------------------------ entry points

    /** Room thread. Using the display block at this cell. */
    @Nonnull
    public static CompletableFuture<Result> useDisplay(@Nonnull World room, @Nonnull Donor donor, int x, int y, int z) {
        MuseumInteriorLayout.Slot slot = MuseumInteriorLayout.current().slotAt(x, y, z);
        if (slot == null) {
            donor.tell(Message.translation(LANG + "display.unknown"));
            return CompletableFuture.completedFuture(Result.of(Kind.NOT_A_DISPLAY, "no slot at " + x + "," + y + "," + z));
        }
        return run(room, donor, List.of(slot), false);
    }

    /** Room thread. Using the donation crate: everything carried that the Museum lacks, each to its own display. */
    @Nonnull
    public static CompletableFuture<Result> useCrate(@Nonnull World room, @Nonnull Donor donor) {
        return run(room, donor, MuseumInteriorLayout.current().slots(), true);
    }

    // ------------------------------------------------------------------------------------------------ the pipeline

    private record Choice(MuseumInteriorLayout.Slot slot, MuseumWing wing) {}

    private record Decision(@Nullable Result stop, List<Choice> reserved, List<MuseumWing> wings) {}

    private record Taken(List<Choice> taken, List<Choice> missed, Map<String, Boolean> rewardFits) {}

    /** {@code paidNow} names the reward steps this donation marked paid, as wingId to the steps' counts. */
    private record Recorded(
        List<Choice> shown, List<Choice> refused, List<ItemStack> rewards, boolean rewardWaiting, List<MuseumWing> completed,
        Map<String, List<Integer>> paidNow
    ) {}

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

    private static CompletableFuture<Result> run(World room, Donor donor, List<MuseumInteriorLayout.Slot> slots, boolean crate) {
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
            MuseumInteriorLayout.Slot near = slots.getFirst();
            donor.give(owed, room, point(near));
        }
        // A display takes its exhibit from the hand only; the crate takes everything carried.
        Map<String, Integer> held = new HashMap<>();
        Map<String, Integer> carried = new HashMap<>();
        for (MuseumInteriorLayout.Slot slot : slots) {
            int inPack = donor.count(slot.itemId());
            carried.put(slot.itemId(), inPack);
            held.put(slot.itemId(), crate ? inPack : donor.held(slot.itemId()));
        }
        int unplaceable = crate ? carriedWithoutDisplay(donor) : 0;
        CompletableFuture<Decision> decided;
        try {
            decided = CompletableFuture.supplyAsync(() -> decide(home, townId, donor, slots, held, carried, crate, unplaceable), home);
        } catch (RuntimeException refused) {
            donor.tell(Message.translation(LANG + "display.noTown"));
            return CompletableFuture.completedFuture(Result.of(Kind.REFUSED, "the town's world takes no work: " + refused));
        }
        return decided.thenCompose(decision -> {
            if (decision.stop() != null) {
                return CompletableFuture.completedFuture(decision.stop());
            }
            return CompletableFuture.supplyAsync(() -> take(donor, decision, crate), room)
                .thenCompose(taken -> {
                    CompletableFuture<Recorded> recording;
                    try {
                        recording = CompletableFuture.supplyAsync(() -> record(home, townId, donor, decision, taken), home);
                    } catch (RuntimeException refused) {
                        // The town's world stopped taking work after the item left the pack: nothing was recorded,
                        // so the item goes straight back.
                        release(townId, decision.reserved());
                        LOG.atWarning().withCause(refused).log("Museum: the world of town %s refused the record; %s items handed back to %s",
                            townId, taken.taken().size(), donor.name());
                        Recorded nothing = new Recorded(List.of(), taken.taken(), List.of(), false, List.of(), Map.of());
                        return CompletableFuture.supplyAsync(() -> show(room, home, townId, donor, nothing, crate), room);
                    }
                    return recording.thenCompose(recorded -> CompletableFuture.supplyAsync(() -> show(room, home, townId, donor, recorded, crate), room));
                })
                .exceptionally(error -> {
                    // Whatever broke, nothing may stay reserved.
                    release(townId, decision.reserved());
                    LOG.atWarning().withCause(error).log("Museum donation failed for %s in town %s", donor.name(), townId);
                    return Result.of(Kind.REFUSED, "error: " + error);
                });
        }).exceptionally(error -> {
            LOG.atWarning().withCause(error).log("Museum donation could not be decided for %s in town %s", donor.name(), townId);
            return Result.of(Kind.REFUSED, "error: " + error);
        });
    }

    /** Room thread. How many different exhibits the donor carries that have no display anywhere in the galleries. */
    private static int carriedWithoutDisplay(Donor donor) {
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        int count = 0;
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                if (layout.slotFor(wing.id(), exhibit.itemId()) == null && donor.count(exhibit.itemId()) > 0) {
                    count++;
                }
            }
        }
        return count;
    }

    /** Town thread. Membership and the rules; reserves what may be donated. */
    private static Decision decide(
        World home, UUID townId, Donor donor, List<MuseumInteriorLayout.Slot> slots, Map<String, Integer> held,
        Map<String, Integer> inPack, boolean crate, int unplaceable
    ) {
        List<Choice> reserved = new ArrayList<>();
        try {
            return decide(home, townId, donor, slots, held, inPack, crate, unplaceable, reserved);
        } catch (RuntimeException e) {
            // A failure while deciding must never leave an exhibit reserved.
            release(townId, reserved);
            throw e;
        }
    }

    private static Decision decide(
        World home, UUID townId, Donor donor, List<MuseumInteriorLayout.Slot> slots, Map<String, Integer> held,
        Map<String, Integer> inPack, boolean crate, int unplaceable, List<Choice> reserved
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
        if (crate && !member) {
            donor.tell(Message.translation(LANG + "display.membersOnly"));
            return stop(Kind.REFUSED, "not a member");
        }
        List<MuseumWing> wings = new ArrayList<>();
        for (MuseumInteriorLayout.Slot slot : slots) {
            MuseumWing wing = catalog.wing(slot.wingId());
            MuseumWing.Exhibit exhibit = wing == null ? null : wing.exhibit(slot.itemId());
            int carried = held.getOrDefault(slot.itemId(), 0);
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
                    if (carried <= 0 && member && inPack.getOrDefault(slot.itemId(), 0) > 0) {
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
            reserved.add(new Choice(slot, wing));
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
            String itemId = choice.slot().itemId();
            if (here && (crate ? donor.takeOne(itemId) : donor.takeHeld(itemId))) {
                taken.add(choice);
            } else {
                missed.add(choice);
            }
        }
        Map<String, Boolean> fits = new HashMap<>();
        for (MuseumWing wing : decision.wings()) {
            for (MuseumWing.Reward reward : wing.rewards()) {
                fits.put(wing.id() + ":" + reward.atCount(), here && donor.fits(MuseumService.stacksFor(reward)));
            }
        }
        return new Taken(taken, missed, fits);
    }

    /** Town thread. Writes the donations, marks reward steps paid, saves, releases every reservation. */
    private static Recorded record(World home, UUID townId, Donor donor, Decision decision, Taken taken) {
        List<Choice> shown = new ArrayList<>();
        List<Choice> refused = new ArrayList<>(taken.taken());
        List<ItemStack> rewards = new ArrayList<>();
        List<MuseumWing> completed = new ArrayList<>();
        boolean waiting = false;
        Map<String, List<Integer>> paidNow = new LinkedHashMap<>();
        try {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = tm == null ? null : tm.getTown(townId);
            if (town == null || taken.taken().isEmpty()) {
                return new Recorded(shown, refused, rewards, false, completed, paidNow);
            }
            Store<EntityStore> store = home.getEntityStore().getStore();
            long day = VillagerReputationService.currentGameEpochDay(store);
            TownMuseum museum = town.getMuseum();
            for (Choice choice : taken.taken()) {
                if (MuseumPolicy.record(museum, choice.wing(), choice.slot().itemId(), donor.name(), donor.uuid().toString(), day)) {
                    PLACED.add(pendingKey(townId, choice.slot()));
                    shown.add(choice);
                    refused.remove(choice);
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
                    if (!Boolean.TRUE.equals(taken.rewardFits().get(wing.id() + ":" + reward.atCount()))) {
                        waiting = true;
                        continue;
                    }
                    if (!MuseumService.rewardItemsExist(reward)) {
                        // An item of this step is not in the game here (its pack is off): the step waits, unpaid.
                        waiting = true;
                        continue;
                    }
                    // Marked before it is handed over: a step is never paid twice.
                    state.markPaid(reward.atCount());
                    paidNow.computeIfAbsent(wing.id(), ignored -> new ArrayList<>()).add(reward.atCount());
                    rewards.addAll(MuseumService.stacksFor(reward));
                    MuseumService.curatorReputation(home, tm, town, donor.uuid(), reward.curatorReputation());
                }
            }
            tm.updateTown(town);
            for (Choice choice : shown) {
                CuriosityEvents.post(CuriosityEvents.MUSEUM_DONATED, townId, donor.uuid(), Map.of(
                    "wingId", choice.wing().id(),
                    "itemId", choice.slot().itemId(),
                    "donated", Integer.toString(MuseumPolicy.donatedCount(museum, choice.wing())),
                    "total", Integer.toString(choice.wing().exhibits().size())));
            }
            for (MuseumWing wing : completed) {
                CuriosityEvents.post(CuriosityEvents.MUSEUM_WING_COMPLETED, townId, donor.uuid(), Map.of("wingId", wing.id()));
            }
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Museum donation could not be fully recorded in town %s", townId);
        } finally {
            release(townId, decision.reserved());
        }
        return new Recorded(shown, refused, rewards, waiting, completed, paidNow);
    }

    /**
     * Room thread. The donor left the room before the end: nothing is dropped on a floor. Reward steps marked paid
     * a moment ago are opened again in the town's own world (they wait in the ledger), and items to hand back are
     * kept for the donor's next Use.
     */
    private static void donorLeft(World home, UUID townId, Donor donor, List<ItemStack> back, Recorded recorded) {
        if (!back.isEmpty()) {
            OWED.merge(donor.uuid(), new ArrayList<>(back), (old, more) -> {
                old.addAll(more);
                return old;
            });
            LOG.atWarning().log("Museum: %s left before %s items could be handed back; they are kept for their next visit (until the server stops)", donor.name(), back.size());
        }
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

    /** Room thread. Hands back what the record refused, gives rewards, stands the exhibits up, tells the donor. */
    private static Result show(World room, World home, UUID townId, Donor donor, Recorded recorded, boolean crate) {
        Vector3d fallback = null;
        List<ItemStack> back = new ArrayList<>();
        for (Choice choice : recorded.refused()) {
            back.add(new ItemStack(choice.slot().itemId(), 1));
            fallback = point(choice.slot());
        }
        List<String> donated = new ArrayList<>();
        for (Choice choice : recorded.shown()) {
            donated.add(choice.slot().itemId());
            fallback = fallback == null ? point(choice.slot()) : fallback;
        }
        if (fallback == null) {
            donor.tell(Message.translation(LANG + "display.notHeld"));
            return Result.of(Kind.REFUSED, "the item left the pack before it could be taken");
        }
        if (!donor.present()) {
            donorLeft(home, townId, donor, back, recorded);
        } else {
            if (!back.isEmpty()) {
                donor.give(back, room, fallback);
            }
            if (!recorded.rewards().isEmpty()) {
                donor.give(recorded.rewards(), room, fallback);
            }
        }
        // Only the slots just filled are touched; nothing else in the room is spawned or removed here.
        List<MuseumInteriorLayout.Slot> slots = new ArrayList<>();
        for (Choice choice : recorded.shown()) {
            slots.add(choice.slot());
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
            donor.cheer();
            // The fossil on the dais and the wing banners follow the collection: let them catch up.
            MuseumFixtures.afterDonation(room, recorded.completed());
        }
        if (donated.isEmpty()) {
            donor.tell(Message.translation(LANG + "display.busy").param("item", Message.translation(itemNameKey(recorded.refused().getFirst().slot().itemId()))));
            return new Result(Kind.REFUSED, List.of(), "the town record refused it; the item was handed back");
        }
        String suffix = !recorded.rewards().isEmpty() ? "Reward" : recorded.rewardWaiting() ? "RewardWaits" : "";
        if (crate) {
            donor.tell(Message.translation(LANG + "crate.summary" + suffix).param("count", Integer.toString(donated.size())));
        } else {
            donor.tell(Message.translation(LANG + "display.donated" + suffix).param("item", Message.translation(itemNameKey(donated.getFirst()))));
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
            PENDING.remove(pendingKey(townId, choice.slot()));
        }
    }

    private static String pendingKey(UUID townId, MuseumInteriorLayout.Slot slot) {
        return townId + ":" + slot.key();
    }

    private static Vector3d point(MuseumInteriorLayout.Slot slot) {
        return new Vector3d(slot.pointX(), slot.pointY(), slot.pointZ());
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
            // Read again: the hand may have changed since the Use was pressed.
            return held(itemId) > 0 && handContainer.removeItemStackFromSlot(handSlot, 1).succeeded();
        }

        @Nullable
        private ItemContainer pack() {
            return ref.isValid() ? InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.EVERYTHING) : null;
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
            ItemContainer pack = pack();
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
            ItemContainer pack = pack();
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
        for (short slot = 0; slot < pack.getCapacity(); slot++) {
            ItemStack stack = pack.getItemStack(slot);
            if (ItemStack.isEmpty(stack) || !itemId.equals(stack.getItemId())) {
                continue;
            }
            if (pack.removeItemStackFromSlot(slot, 1).succeeded()) {
                return true;
            }
        }
        return false;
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
