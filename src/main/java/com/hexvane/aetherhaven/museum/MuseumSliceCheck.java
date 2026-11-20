package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.PersistentWorldSupport;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * {@code /ah test museumslice}: the walk-in Museum, proved on real entities.
 *
 * <p>From the console: makes a fixture town in the default world, opens its interior, donates three relics through
 * {@link MuseumDonations#useDisplay} (the handler the display block's Use calls), then counts the display entities in
 * the interior world against the town record and checks each stands on its slot. It also tries a duplicate, a
 * stranger and an empty hand, and breaks the room on purpose to see it repaired. The fixture town and its interior
 * are left in place for {@code /ah test museumsliceafter}, which is run after a restart in the same folder: it finds
 * the kept interior and counts again without spawning anything. For test servers only.
 *
 * <p>From a player: outside, walks into the interior of the caller's town (no Museum building needed); inside, gives
 * the caller two relics and uses the first two displays as the caller.
 */
final class MuseumSliceCheck extends AbstractAsyncCommand {
    static final String PREFIX = "Museum slice check: ";
    static final String AFTER_PREFIX = "Museum slice restart check: ";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    MuseumSliceCheck() {
        super("museumslice", "Walk-in Museum: donate through the display handler and count the real displays");
        setPermissionGroups("hytale:WorldEditor");
    }

    private static Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-slice-fixture.txt");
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

    private static Consumer<String> reporter(CommandContext ctx) {
        return text -> {
            ctx.sendMessage(Message.raw(text));
            LOGGER.atInfo().log(text);
        };
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        Consumer<String> report = reporter(ctx);
        if (ctx.isPlayer()) {
            return asPlayer(ctx.senderAsPlayerRef(), report);
        }
        List<String> facts = new ArrayList<>();
        return headless(facts).orTimeout(90, TimeUnit.SECONDS).handle((done, error) -> {
            report.accept(error == null
                ? PREFIX + "PASS. " + String.join(" ", facts)
                : PREFIX + "FAIL at " + root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
            return null;
        });
    }

    private static List<MuseumInteriorLayout.Slot> relicSlots(MuseumInteriorLayout layout) {
        List<MuseumInteriorLayout.Slot> slots = new ArrayList<>();
        for (MuseumInteriorLayout.Slot slot : layout.slots()) {
            if ("relics".equals(slot.wingId())) {
                slots.add(slot);
            }
        }
        return slots;
    }

    private static CompletableFuture<Void> headless(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        if (plugin == null || home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
        }
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        List<MuseumInteriorLayout.Slot> slots = relicSlots(layout);
        UUID townId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        SimpleItemContainer pack = new SimpleItemContainer((short) 54);
        SimpleItemContainer strangerPack = new SimpleItemContainer((short) 4);
        MuseumDonations.PackDonor member = new MuseumDonations.PackDonor(owner, "SliceCheck", pack);
        MuseumDonations.PackDonor stranger = new MuseumDonations.PackDonor(UUID.randomUUID(), "Stranger", strangerPack);
        // Two more members' packs for the race. They share the owner's id: what matters is two packs acting at once.
        SimpleItemContainer racePackA = new SimpleItemContainer((short) 18);
        SimpleItemContainer racePackB = new SimpleItemContainer((short) 18);
        MuseumDonations.PackDonor racerA = new MuseumDonations.PackDonor(owner, "RacerA", racePackA);
        MuseumDonations.PackDonor racerB = new MuseumDonations.PackDonor(owner, "RacerB", racePackB);
        World[] interiorBox = new World[1];
        int[] rewardGold = new int[1];
        int[] total = new int[1];
        List<KindUse> kindUses = kindUses(layout);
        List<String> crateExpected = new ArrayList<>();
        return CompletableFuture.supplyAsync(() -> {
            require(MuseumService.available(), "setup", "the Museum pack is not loaded");
            require(slots.size() >= 8, "layout", "the relics wing has only " + slots.size() + " slots");
            MuseumWing wing = MuseumCatalog.current().wing("relics");
            require(wing != null, "catalog", "the relics wing did not load");
            for (MuseumInteriorLayout.Slot slot : slots) {
                require(wing.has(slot.itemId()), "layout", "slot item " + slot.itemId() + " is not a relic of this game");
            }
            require(PersistentWorldSupport.shouldPersistWorldData(home), "setup", "the default world does not save town data");
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = new TownRecord(townId, owner, home.getName(), 4096, 128, 4096, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Slice Fixture");
            tm.putTown(town);
            facts.add("Layout " + (layout.standIn() ? "STAND-IN (no interior.json in the pack)" : "version " + layout.layoutVersion() + " from the pack")
                + ", " + layout.modules().size() + " modules, " + slots.size() + " relic slots.");
            return town;
        }, home)
            .thenCompose(town -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
            .thenCompose(interior -> {
                interiorBox[0] = interior;
                require(MuseumInteriorService.isInterior(interior) && townId.equals(MuseumInteriorService.townIdOf(interior)), "interior", "the world made is not this town's interior");
                facts.add("Interior " + interior.getName() + " made.");
                // Three relics, a second copy of the first, and one relic for the stranger.
                pack.addItemStack(new ItemStack(slots.get(0).itemId(), 2));
                pack.addItemStack(new ItemStack(slots.get(1).itemId(), 1));
                pack.addItemStack(new ItemStack(slots.get(2).itemId(), 1));
                strangerPack.addItemStack(new ItemStack(slots.get(3).itemId(), 1));
                return use(interior, member, slots.get(0));
            })
            .thenCompose(first -> {
                require(first.kind() == MuseumDonations.Kind.DONATED, "donate 1", first.kind() + " " + first.detail());
                return use(interiorBox[0], member, slots.get(1));
            })
            .thenCompose(second -> {
                require(second.kind() == MuseumDonations.Kind.DONATED, "donate 2", second.kind() + " " + second.detail());
                return use(interiorBox[0], member, slots.get(2));
            })
            .thenCompose(third -> {
                require(third.kind() == MuseumDonations.Kind.DONATED, "donate 3", third.kind() + " " + third.detail());
                return use(interiorBox[0], member, slots.get(0));
            })
            .thenCompose(again -> {
                require(again.kind() == MuseumDonations.Kind.SHOWN, "duplicate", "a second copy got " + again.kind());
                require(member.count(slots.get(0).itemId()) == 1, "duplicate", "the second copy left the pack");
                return use(interiorBox[0], stranger, slots.get(3));
            })
            .thenCompose(outsider -> {
                require(outsider.kind() == MuseumDonations.Kind.REFUSED, "stranger", "a non-member got " + outsider.kind());
                require(stranger.count(slots.get(3).itemId()) == 1, "stranger", "the stranger's relic left the pack");
                return use(interiorBox[0], member, slots.get(4));
            })
            .thenCompose(empty -> {
                require(empty.kind() == MuseumDonations.Kind.EMPTY, "empty hand", "an empty hand got " + empty.kind());
                // The relic is in the pack but not in the hand: a display must leave it there.
                MuseumInteriorLayout.Slot carriedOnly = slots.get(8 % slots.size());
                pack.addItemStack(new ItemStack(carriedOnly.itemId(), 1));
                member.hold(null);
                return useAt(interiorBox[0], member, carriedOnly.x(), carriedOnly.y(), carriedOnly.z());
            })
            .thenCompose(notHeld -> {
                MuseumInteriorLayout.Slot carriedOnly = slots.get(8 % slots.size());
                require(notHeld.kind() == MuseumDonations.Kind.EMPTY && member.count(carriedOnly.itemId()) == 1, "in the pack, not in the hand",
                    "a relic carried but not held got " + notHeld.kind() + " and " + member.count(carriedOnly.itemId()) + " are left in the pack");
                // Something else in the hand (the spare copy of the first relic): the display takes neither.
                member.hold(slots.get(0).itemId());
                return useAt(interiorBox[0], member, carriedOnly.x(), carriedOnly.y(), carriedOnly.z());
            })
            .thenCompose(otherInHand -> {
                MuseumInteriorLayout.Slot carriedOnly = slots.get(8 % slots.size());
                require(otherInHand.kind() == MuseumDonations.Kind.EMPTY && member.count(carriedOnly.itemId()) == 1 && member.count(slots.get(0).itemId()) == 1,
                    "another find in the hand", "a display used with another find in the hand got " + otherInHand.kind() + " " + otherInHand.detail());
                member.hold(null);
                facts.add("Three relics donated from the hand through the display handler; a duplicate, a stranger, an empty hand, a relic carried in the pack but not held, and another find held at that relic's display changed nothing.");
                return count(home, interiorBox[0], townId, layout, 3, "after donating");
            })
            .thenCompose(line -> {
                facts.add(line);
                return MuseumInteriorService.reconcile(home, interiorBox[0], townId);
            })
            .thenCompose(result -> {
                require(result.spawned() == 0 && result.removed() == 0 && result.kept() == 3, "make it match", "a room that was right got " + result);
                // Break the room: take one display away, stand a twin on another slot and a stray on an empty one.
                return CompletableFuture.supplyAsync(() -> {
                    World interior = interiorBox[0];
                    MuseumInteriorLayout.Slot gone = slots.get(0);
                    for (MuseumDisplayPlan.Found found : MuseumDisplayService.list(interior)) {
                        if (MuseumDisplayPlan.slotOf(List.of(gone), found.x(), found.y(), found.z()) != null) {
                            MuseumDisplayService.remove(interior, found.id());
                        }
                    }
                    MuseumInteriorLayout.Slot twin = slots.get(1);
                    MuseumDisplayService.spawn(interior, twin.itemId(), new Vector3d(twin.pointX(), twin.pointY(), twin.pointZ()), 0f);
                    MuseumInteriorLayout.Slot stray = slots.get(4);
                    MuseumDisplayService.spawn(interior, stray.itemId(), new Vector3d(stray.pointX(), stray.pointY(), stray.pointZ()), 0f);
                    return MuseumDisplayService.list(interior).size();
                }, interiorBox[0]);
            })
            .thenCompose(broken -> {
                require(broken == 4, "make it match", "the broken room holds " + broken + " displays, expected 4");
                return MuseumInteriorService.reconcile(home, interiorBox[0], townId);
            })
            .thenCompose(result -> {
                require(result.spawned() == 1 && result.removed() == 2, "make it match", "a broken room got " + result);
                return count(home, interiorBox[0], townId, layout, 3, "after repair");
            })
            .thenCompose(line -> {
                facts.add("A room broken on purpose (one display removed, one twin, one stray) was repaired: 1 spawned, 2 removed. " + line);
                // Every kind of display, two exhibits each, the second one used on the furniture's farthest cell.
                if (!layout.standIn()) {
                    require(kindUses.size() == 10, "kinds", "the layout gives only " + kindUses.size() + " of the ten uses (two for each of plinth, case, wall, tank, shelf): " + kindUses);
                }
                CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
                for (KindUse use : kindUses) {
                    chain = chain.thenCompose(ignored -> {
                        pack.addItemStack(new ItemStack(use.slot().itemId(), 1));
                        member.hold(use.slot().itemId());
                        return useAt(interiorBox[0], member, use.cell()[0], use.cell()[1], use.cell()[2]);
                    }).thenAccept(result -> require(result.kind() == MuseumDonations.Kind.DONATED && result.donated().equals(List.of(use.slot().itemId())),
                        "kind " + use.what(), use.slot().key() + " used at " + java.util.Arrays.toString(use.cell()) + " got " + result.kind() + " " + result.donated() + " " + result.detail()));
                }
                return chain;
            })
            .thenCompose(ignored -> {
                total[0] = 3 + kindUses.size();
                return count(home, interiorBox[0], townId, layout, total[0], "after every kind of display");
            })
            .thenCompose(line -> {
                List<String> said = new ArrayList<>();
                for (KindUse use : kindUses) {
                    said.add(use.toString());
                }
                facts.add("Every kind of display took its exhibit from the hand: " + String.join("; ", said) + ". " + line);
                // The crate, with a mixed pack: two relics, one find for every other wing, next to the spare copy of
                // a relic already shown, the relic carried earlier and whatever rewards came in.
                pack.addItemStack(new ItemStack(slots.get(5).itemId(), 1));
                pack.addItemStack(new ItemStack(slots.get(6).itemId(), 1));
                return MuseumInteriorService.shownKeys(home, townId);
            })
            .thenCompose(shown -> {
                Set<String> wingsFed = new java.util.HashSet<>(Set.of("relics"));
                for (MuseumInteriorLayout.Slot slot : layout.slots()) {
                    MuseumWing wing = MuseumCatalog.current().wing(slot.wingId());
                    if (wing != null && wing.has(slot.itemId()) && !shown.contains(slot.key()) && member.count(slot.itemId()) == 0 && wingsFed.add(slot.wingId())) {
                        pack.addItemStack(new ItemStack(slot.itemId(), 1));
                    }
                }
                // What the crate must take: everything carried that the record lacks and that has a display.
                for (MuseumInteriorLayout.Slot slot : layout.slots()) {
                    MuseumWing wing = MuseumCatalog.current().wing(slot.wingId());
                    if (wing != null && wing.has(slot.itemId()) && !shown.contains(slot.key()) && member.count(slot.itemId()) > 0) {
                        crateExpected.add(slot.itemId());
                    }
                }
                return crate(interiorBox[0], member);
            })
            .thenCompose(crate -> {
                require(crate.kind() == MuseumDonations.Kind.DONATED && Set.copyOf(crate.donated()).equals(Set.copyOf(crateExpected)) && crate.donated().size() == crateExpected.size(),
                    "crate", crate.kind() + " took " + crate.donated() + ", expected " + crateExpected + " (" + crate.detail() + ")");
                require(crateExpected.size() >= 3, "crate", "the mixed pack held only " + crateExpected);
                require(member.count(slots.get(0).itemId()) == 1, "crate", "the crate took a relic the Museum already shows");
                total[0] += crateExpected.size();
                return crate(interiorBox[0], stranger);
            })
            .thenCompose(outsider -> {
                require(outsider.kind() == MuseumDonations.Kind.REFUSED && stranger.count(slots.get(3).itemId()) == 1, "crate", "a stranger's crate use got " + outsider.kind());
                // Every reward step reached is marked paid exactly when its items exist, and the gold in the pack is
                // the gold of those steps, less the one coin the crate put on show.
                return CompletableFuture.supplyAsync(() -> {
                    TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
                    TownMuseum museum = town.getMuseum();
                    int gold = 0;
                    for (MuseumWing wing : MuseumCatalog.current().wings()) {
                        int donated = MuseumPolicy.donatedCount(museum, wing);
                        for (MuseumWing.Reward reward : wing.rewards()) {
                            boolean reached = MuseumPolicy.neededFor(wing, reward) <= donated && MuseumService.rewardItemsExist(reward);
                            boolean paid = museum.wing(wing.id()).paid(reward.atCount());
                            require(reached == paid, "rewards", "step " + reward.atCount() + " of " + wing.id() + " is " + (paid ? "" : "not ") + "marked paid with " + donated + " donated");
                            gold += paid ? reward.goldCoins() : 0;
                        }
                    }
                    return gold;
                }, home);
            })
            .thenCompose(gold -> {
                String coin = com.hexvane.aetherhaven.economy.GoldCoinPayment.coinItemId();
                int paid = member.count(coin);
                int onShow = crateExpected.contains(coin) ? 1 : 0;
                require(gold > 0 && paid == gold - onShow, "rewards", "the donor holds " + paid + " gold coins, the reward steps paid give " + gold + " and " + onShow + " coin went on show");
                rewardGold[0] = gold;
                return count(home, interiorBox[0], townId, layout, total[0], "after the crate");
            })
            .thenCompose(line -> {
                facts.add("The donation crate took everything carried that the Museum lacked (" + crateExpected.size() + " finds: " + crateExpected + "), each to its own display, and left the spare copy; a stranger's crate use changed nothing; every reward step reached is marked paid once (" + rewardGold[0] + " gold in all). " + line);
                // Two members use the same empty display at the same moment, each carrying the relic.
                String contested = slots.get(7).itemId();
                racePackA.addItemStack(new ItemStack(contested, 1));
                racePackB.addItemStack(new ItemStack(contested, 1));
                CompletableFuture<MuseumDonations.Result> a = use(interiorBox[0], racerA, slots.get(7));
                CompletableFuture<MuseumDonations.Result> b = use(interiorBox[0], racerB, slots.get(7));
                return a.thenCombine(b, (first, second) -> List.of(first, second));
            })
            .thenCompose(pair -> {
                String contested = slots.get(7).itemId();
                long donated = pair.stream().filter(result -> result.kind() == MuseumDonations.Kind.DONATED).count();
                int left = racerA.count(contested) + racerB.count(contested);
                require(donated == 1 && left == 1, "two at once", donated + " of two donations went through and " + left + " relics are left in the two packs ("
                    + pair.get(0).kind() + " " + pair.get(0).detail() + "; " + pair.get(1).kind() + " " + pair.get(1).detail() + ")");
                total[0] += 1;
                return count(home, interiorBox[0], townId, layout, total[0], "after two members used one display at once");
            })
            .thenCompose(line -> {
                facts.add("Two members used one empty display at the same moment: one relic went on show, the other stayed in its pack. " + line);
                return CompletableFuture.runAsync(() -> {
                    AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).saveToDisk();
                    try {
                        Files.createDirectories(marker().getParent());
                        Files.writeString(marker(), townId + "\n" + total[0]);
                    } catch (IOException e) {
                        throw new IllegalStateException("save: " + e);
                    }
                    facts.add("Town " + townId + " saved for the restart check.");
                }, home);
            });
    }

    private static CompletableFuture<MuseumDonations.Result> crate(World interior, MuseumDonations.Donor donor) {
        return CompletableFuture.supplyAsync(() -> MuseumDonations.useCrate(interior, donor), interior).thenCompose(future -> future);
    }

    /** Takes the slot's exhibit into the hand (whether or not the pack has one) and uses the display's main cell. */
    private static CompletableFuture<MuseumDonations.Result> use(World interior, MuseumDonations.PackDonor donor, MuseumInteriorLayout.Slot slot) {
        donor.hold(slot.itemId());
        return useAt(interior, donor, slot.x(), slot.y(), slot.z());
    }

    private static CompletableFuture<MuseumDonations.Result> useAt(World interior, MuseumDonations.Donor donor, int x, int y, int z) {
        return CompletableFuture.supplyAsync(() -> MuseumDonations.useDisplay(interior, donor, x, y, z), interior)
            .thenCompose(future -> future);
    }

    /** One Use of the kinds pass: the slot, the cell of its furniture that is pressed, and words for the report. */
    private record KindUse(MuseumInteriorLayout.Slot slot, int[] cell, String what) {
        @Override
        public String toString() {
            return what + " " + slot.key();
        }
    }

    /**
     * Two slots of every kind of display outside the Relics wing (which the first steps use). The second of a kind is
     * pressed on the furniture's farthest cell: the top of a case, the upper right cell of a shelf.
     */
    private static List<KindUse> kindUses(MuseumInteriorLayout layout) {
        List<KindUse> uses = new ArrayList<>();
        MuseumCatalog catalog = MuseumCatalog.current();
        for (String kind : List.of("plinth", "case", "wall", "tank", "shelf")) {
            int taken = 0;
            for (MuseumInteriorLayout.Slot slot : layout.slots()) {
                MuseumWing wing = catalog.wing(slot.wingId());
                if (!kind.equals(slot.kind()) || "relics".equals(slot.wingId()) || wing == null || !wing.has(slot.itemId())) {
                    continue;
                }
                List<int[]> cells = slot.cells();
                boolean filler = taken == 1 && cells.size() > 1;
                uses.add(new KindUse(slot, filler ? cells.getLast() : cells.getFirst(), kind + (filler ? " (used on its filler cell)" : "")));
                if (++taken == 2) {
                    break;
                }
            }
        }
        return uses;
    }

    /**
     * Counts the real display entities in the interior against the town record. Wakes the room, waits for stored
     * entities, never spawns. Fails unless exactly {@code expected} exhibits are in the record AND on their slots.
     */
    private static CompletableFuture<String> count(World home, World interior, UUID townId, MuseumInteriorLayout layout, int expected, String when) {
        return MuseumInteriorService.shownKeys(home, townId).thenCompose(shown -> {
            require(shown.size() == expected, "count " + when, "the town record shows " + shown.size() + " exhibits, expected " + expected);
            return MuseumDisplayService.wake(interior, MuseumDisplayService.cellsOf(layout.slots()))
                .thenCompose(ignored -> MuseumDisplayService.settle(interior, expected, 20000))
                .thenCompose(found -> CompletableFuture.supplyAsync(() -> {
                    String wrong = MuseumDisplayPlan.mismatch(layout.slots(), slot -> shown.contains(slot.key()), found);
                    require(found.size() == expected && wrong == null, "count " + when,
                        found.size() + " display entities in " + interior.getName() + " against " + shown.size() + " in the town record" + (wrong == null ? "" : ": " + wrong));
                    // Wing by wing, and each display inside the cells of its own furniture.
                    java.util.Map<String, int[]> wings = new java.util.TreeMap<>();
                    java.util.Map<String, String> sizes = new java.util.TreeMap<>();
                    for (MuseumInteriorLayout.Slot slot : layout.slots()) {
                        if (shown.contains(slot.key())) {
                            wings.computeIfAbsent(slot.wingId(), ignored -> new int[2])[0]++;
                        }
                    }
                    for (MuseumDisplayPlan.Found display : found) {
                        MuseumInteriorLayout.Slot slot = MuseumDisplayPlan.slotOf(layout.slots(), display.x(), display.y(), display.z());
                        require(slot != null && slot.holds(display.x(), display.y(), display.z()), "count " + when,
                            "the display of " + display.itemId() + " at " + display.x() + ", " + display.y() + ", " + display.z() + " is outside its furniture's cells");
                        wings.computeIfAbsent(slot.wingId(), ignored -> new int[2])[1]++;
                        sizes.merge(slot.kind(), String.format(java.util.Locale.ROOT, "%.2f", MuseumDisplayService.scaleOf(interior, display.id())),
                            (old, more) -> old.contains(more) ? old : old + "/" + more);
                    }
                    List<String> byWing = new ArrayList<>();
                    for (java.util.Map.Entry<String, int[]> wing : wings.entrySet()) {
                        require(wing.getValue()[0] == wing.getValue()[1], "count " + when,
                            "wing " + wing.getKey() + " has " + wing.getValue()[1] + " display entities against " + wing.getValue()[0] + " in the town record");
                        byWing.add(wing.getKey() + " " + wing.getValue()[1]);
                    }
                    // What block each shown exhibit stands on. With a real layout that must be museum furniture.
                    Set<String> furniture = new java.util.TreeSet<>();
                    for (MuseumInteriorLayout.Slot slot : layout.slots()) {
                        if (shown.contains(slot.key())) {
                            var block = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(interior, slot.x(), slot.y(), slot.z());
                            furniture.add(block == null ? "nothing" : block.getId());
                        }
                    }
                    if (!layout.standIn()) {
                        for (String block : furniture) {
                            require(block.startsWith("Aetherhaven_Museum_"), "count " + when, "a shown exhibit stands on " + block + ", not on museum furniture");
                        }
                    }
                    // A critter whose caged role this server has must be alive in its tank, not an item behind glass.
                    int wantedAlive = 0;
                    for (MuseumInteriorLayout.Slot slot : layout.slots()) {
                        if (shown.contains(slot.key()) && "tank".equals(slot.kind()) && MuseumExhibitCritters.cagedRole(slot.itemId()) != null) {
                            wantedAlive++;
                        }
                    }
                    int alive = MuseumExhibitCritters.list(interior).size();
                    require(alive == wantedAlive, "count " + when,
                        alive + " live creatures in the tanks against " + wantedAlive + " donated critters that have a caged role on this server");
                    return "Counted " + when + ": " + found.size() + " display entities in " + interior.getName() + ", " + shown.size()
                        + " exhibits in the town record (wing by wing: " + String.join(", ", byWing) + "), each display on its own slot's point, inside its own furniture's cells, holding its own exhibit, on "
                        + furniture + "; sizes sent by kind " + sizes + "; " + alive + " of them are live creatures, one in each donated critter's tank.";
                }, interior));
        });
    }

    /** Puts one of the item into the caller's hand; what was there goes into the pack. A test server command only. */
    private static void intoHand(ItemContainer hand, short slot, ItemContainer pack, String itemId) {
        ItemStack before = hand.getItemStack(slot);
        hand.setItemStackForSlot(slot, new ItemStack(itemId, 1));
        if (!ItemStack.isEmpty(before)) {
            pack.addItemStack(before);
        }
    }

    /** A player: outside, go in; inside, hold a find and use its display, for two relics and then every kind. */
    private static CompletableFuture<Void> asPlayer(Ref<EntityStore> player, Consumer<String> report) {
        if (player == null || !player.isValid()) {
            report.accept(PREFIX + "FAIL at setup: the caller has no entity.");
            return CompletableFuture.completedFuture(null);
        }
        World world = player.getStore().getExternalData().getWorld();
        return CompletableFuture.runAsync(() -> {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            Store<EntityStore> store = world.getEntityStore().getStore();
            PlayerRef playerRef = player.isValid() ? store.getComponent(player, PlayerRef.getComponentType()) : null;
            if (plugin == null || playerRef == null) {
                report.accept(PREFIX + "FAIL at setup: the caller left.");
                return;
            }
            if (!MuseumInteriorService.isInterior(world)) {
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
                TownRecord town = TownPlayerResolution.resolveActiveTown(world, store, player, tm);
                if (town == null) {
                    report.accept(PREFIX + "FAIL at setup: the caller has no town here.");
                    return;
                }
                MuseumInteriorService.enter(world, player, town.getTownId()).whenComplete((interior, error) -> report.accept(error == null
                    ? PREFIX + "player IN. " + playerRef.getUsername() + " sent to " + interior.getName() + "."
                    : PREFIX + "FAIL at entering: " + root(error)));
                return;
            }
            List<MuseumInteriorLayout.Slot> slots = relicSlots(MuseumInteriorLayout.current());
            List<KindUse> kinds = kindUses(MuseumInteriorLayout.current());
            ItemContainer inventory = InventoryComponent.getCombined(store, player, InventoryComponent.EVERYTHING);
            InventoryComponent.Hotbar hotbar = store.getComponent(player, InventoryComponent.Hotbar.getComponentType());
            if (slots.size() < 4 || inventory == null || hotbar == null) {
                report.accept(PREFIX + "FAIL at setup: no slots, no pack or no hotbar.");
                return;
            }
            // The caller's real hand: the active hotbar slot, exactly what a block Use is given. Nothing is taken
            // from anywhere else, so every donation below is a find that was put into that hand first.
            ItemContainer hand = hotbar.getInventory();
            short handSlot = (short) Math.max(0, hotbar.getActiveSlot());
            MuseumDonations.Donor donor = new MuseumDonations.PlayerDonor(player, playerRef, hand, handSlot);
            UUID townId = MuseumInteriorService.townIdOf(world);
            intoHand(hand, handSlot, inventory, slots.get(0).itemId());
            MuseumDonations.useDisplay(world, donor, slots.get(0).x(), slots.get(0).y(), slots.get(0).z())
                .thenCompose(first -> CompletableFuture.supplyAsync(() -> {
                    intoHand(hand, handSlot, inventory, slots.get(1).itemId());
                    return MuseumDonations.useDisplay(world, donor, slots.get(1).x(), slots.get(1).y(), slots.get(1).z());
                }, world)
                    .thenCompose(future -> future)
                    .thenCompose(second -> CompletableFuture.supplyAsync(() -> MuseumDisplayService.list(world).size(), world)
                        .thenAccept(displays -> report.accept(PREFIX + "player USE. " + playerRef.getUsername() + " used two displays in "
                            + world.getName() + " (town " + townId + "): " + first.kind() + ", " + second.kind() + "; display entities in the room now: " + displays + "."))))
                .thenCompose(ignored -> {
                    // Then one exhibit on every kind of display, and a second one pressed on a filler cell.
                    CompletableFuture<List<String>> chain = CompletableFuture.completedFuture(new ArrayList<>());
                    for (KindUse use : kinds) {
                        chain = chain.thenCompose(said -> CompletableFuture.supplyAsync(() -> {
                            intoHand(hand, handSlot, inventory, use.slot().itemId());
                            return MuseumDonations.useDisplay(world, donor, use.cell()[0], use.cell()[1], use.cell()[2]);
                        }, world).thenCompose(future -> future).thenApply(result -> {
                            said.add(use + " at " + String.format(java.util.Locale.ROOT, "%.3f, %.3f, %.3f", use.slot().pointX(), use.slot().pointY(), use.slot().pointZ()) + " " + result.kind());
                            return said;
                        }));
                    }
                    return chain.thenAccept(said -> report.accept(PREFIX + "player KINDS. " + String.join("; ", said) + "."));
                })
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                    // Something else in the hand and the wanted relic only in the pack: the display may take neither.
                    intoHand(hand, handSlot, inventory, slots.get(3).itemId());
                    inventory.addItemStack(new ItemStack(slots.get(2).itemId(), 1));
                    return MuseumDonations.useDisplay(world, donor, slots.get(2).x(), slots.get(2).y(), slots.get(2).z());
                }, world).thenCompose(future -> future))
                .thenCompose(result -> CompletableFuture.runAsync(() -> report.accept(PREFIX + "player HAND RULE. With " + slots.get(3).itemId()
                    + " in the hand and " + slots.get(2).itemId() + " only in the pack, that relic's display answered " + result.kind() + " (" + result.detail()
                    + "); still carried: " + donor.count(slots.get(2).itemId()) + " and " + donor.count(slots.get(3).itemId()) + "."), world))
                .exceptionally(error -> {
                    report.accept(PREFIX + "FAIL at player use: " + root(error));
                    return null;
                });
        }, world);
    }

    /** {@code /ah test museumsliceafter}: after a restart, the kept interior still shows exactly the town record. */
    static final class After extends AbstractAsyncCommand {
        After() {
            super("museumsliceafter", "Walk-in Museum: after a restart, count the kept displays without spawning any");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            return run().orTimeout(60, TimeUnit.SECONDS).handle((line, error) -> {
                report.accept(error == null ? AFTER_PREFIX + "PASS. " + line : AFTER_PREFIX + "FAIL at " + root(error).getMessage());
                return null;
            });
        }

        private static CompletableFuture<String> run() {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            World home = Universe.get().getDefaultWorld();
            UUID townId;
            int expected;
            try {
                String[] lines = Files.readString(marker()).trim().split("\\s+");
                townId = UUID.fromString(lines[0]);
                expected = lines.length > 1 ? Integer.parseInt(lines[1]) : 3;
            } catch (IOException | RuntimeException e) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no fixture marker from museumslice (" + e + ")"));
            }
            if (plugin == null || home == null) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
            }
            MuseumInteriorLayout layout = MuseumInteriorLayout.current();
            String name = MuseumInteriorService.worldName(townId);
            return CompletableFuture.supplyAsync(() -> {
                TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
                require(town != null, "town", "the fixture town " + townId + " is not in the saved towns of " + home.getName());
                Set<String> shown = MuseumInteriorService.shownKeysNow(home, townId);
                require(expected > 0 && shown.size() == expected, "town", "the saved town record shows " + shown.size() + " exhibits, expected " + expected);
                return shown;
            }, home).thenCompose(shown -> {
                World already = Universe.get().getWorld(name);
                String how = already != null ? "was loaded by the server at start" : "was not loaded at start and was loaded from its folder";
                require(already != null || Universe.get().isWorldLoadable(name), "interior", "no world " + name + " on this server");
                CompletableFuture<World> world = already != null ? CompletableFuture.completedFuture(already) : Universe.get().loadWorld(name);
                return world.thenCompose(interior -> {
                    require(MuseumInteriorService.homeOf(townId) == home, "interior", "the interior does not lead back to its town's world");
                    return count(home, interior, townId, layout, expected, "after the restart")
                        .thenApply(line -> "The interior " + how + ". " + line + " Nothing was spawned by this check.");
                });
            });
        }
    }
}
