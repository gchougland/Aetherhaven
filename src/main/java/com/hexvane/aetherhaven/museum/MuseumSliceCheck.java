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
        return said -> {
            String text = MuseumInteriorService.checkLine(said);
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

    // m2-glue2: the check runs on the REAL generated museum. A pick is one exhibit of the plan and the cell a visitor
    // presses for it (its mount's anchor, or its habitat's hatch or gate); the first museum's slots are gone.

    /** One exhibit of the generated plan, the cell a visitor presses for it, and the way it is really shown here. */
    private record Pick(MuseumSeat seat, int[] cell, String way) {
        String itemId() {
            return seat.itemId();
        }

        String key() {
            return seat.key();
        }

        @Override
        public String toString() {
            return way + " " + seat.key() + " in " + seat.roomId() + " at " + cell[0] + "," + cell[1] + "," + cell[2];
        }
    }

    private static int[] useCell(MuseumPlanGenerator.Plan plan, MuseumSeat seat) {
        if (seat.mountId() != null) {
            MuseumMount mount = plan.mount(seat.roomId(), seat.mountId());
            return mount == null ? null : new int[] {mount.x(), mount.y(), mount.z()};
        }
        MuseumHabitat habitat = seat.habitatId() == null ? null : plan.habitat(seat.roomId(), seat.habitatId());
        return habitat == null || habitat.use() == null ? null : new int[] {habitat.use().x(), habitat.use().y(), habitat.use().z()};
    }

    /** Every bound seat of one wing whose item this server has, in plan order. */
    private static List<Pick> picksOf(MuseumPlanGenerator.Plan plan, String wingId) {
        List<Pick> picks = new ArrayList<>();
        for (MuseumSeat seat : plan.seats()) {
            int[] cell = seat.itemId() == null || !wingId.equals(seat.wingId()) ? null : useCell(plan, seat);
            if (cell != null && com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(seat.itemId()) != null) {
                picks.add(new Pick(seat, cell, seat.show()));
            }
        }
        return picks;
    }

    /**
     * The ways of showing as a visitor meets them: the engine's words, with a habitat split into the swimmer (a fish
     * at a Keeper's Hatch) and the walker (a critter at a Release Gate or on a leash).
     */
    static String visitorWay(com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, MuseumSeat seat) {
        String way = MuseumDisplayService.wayOf(context, seat);
        if (MuseumShows.HABITAT.equals(way) && seat.habitatId() != null) {
            MuseumHabitat habitat = context.plan().habitat(seat.roomId(), seat.habitatId());
            return habitat != null && MuseumHabitat.SWIM.equals(habitat.mode()) ? "swimmer" : "walker";
        }
        return way;
    }

    /**
     * Interior thread. The first exhibit of every way of showing outside the given wings that is not yet on show, in
     * plan order, and (under the keys {@code item#2} and {@code item#3}) two more of the item way for the break step.
     */
    static java.util.Map<String, MuseumSeat> firstOfEveryWay(com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, Set<String> notWings) {
        java.util.Map<String, MuseumSeat> first = new java.util.LinkedHashMap<>();
        for (MuseumSeat seat : context.plan().seats()) {
            if (seat.itemId() == null || notWings.contains(seat.wingId()) || context.shown(seat) || useCell(context.plan(), seat) == null
                || com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(seat.itemId()) == null) {
                continue;
            }
            String way = visitorWay(context, seat);
            if (first.putIfAbsent(way, seat) != null && MuseumShows.ITEM.equals(way)) {
                if (first.putIfAbsent("item#2", seat) != null) {
                    first.putIfAbsent("item#3", seat);
                }
            }
        }
        return first;
    }

    /**
     * m2-tests5, interior thread. How many free exhibits outside the given wings (the candidates of
     * {@link #firstOfEveryWay}) would stand as a real block but are shown as item displays by a pose entry.
     */
    static int posedBlockSeats(com.hexvane.aetherhaven.museum.show.MuseumShow.Context context, Set<String> notWings) {
        int posed = 0;
        for (MuseumSeat seat : context.plan().seats()) {
            if (seat.itemId() == null || notWings.contains(seat.wingId()) || context.shown(seat) || useCell(context.plan(), seat) == null
                || com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(seat.itemId()) == null) {
                continue;
            }
            posed += MuseumDisplayService.blockAsItem(context, seat) ? 1 : 0;
        }
        return posed;
    }

    private static int sum(java.util.Map<String, Integer> counts) {
        int total = 0;
        for (int value : counts.values()) {
            total += value;
        }
        return total;
    }

    /**
     * m2-box6: the fixture town's id. The week's Wanted piece follows the town id, and a Wanted piece the check places
     * pays a bounty into the donor's pack. {@code AH_SLICE_WANTED=placed} picks a town whose Wanted piece is the first
     * relic placed by hand, {@code other} one whose Wanted piece is none of the relics, unset any town at all.
     */
    private static UUID chooseTown(World home, List<Pick> slots, List<String> facts) {
        String mode = System.getenv("AH_SLICE_WANTED");
        if (mode == null || mode.isBlank() || slots.isEmpty()) {
            return UUID.randomUUID();
        }
        long day = CompletableFuture.supplyAsync(
            () -> com.hexvane.aetherhaven.reputation.VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore()), home).join();
        Set<String> relics = new java.util.HashSet<>();
        for (Pick pick : slots) {
            relics.add(pick.key());
        }
        for (int tries = 0; tries < 20000; tries++) {
            UUID id = UUID.randomUUID();
            String wanted = MuseumWanted.pick(id, null, day);
            boolean ok = "placed".equals(mode) ? slots.get(0).key().equals(wanted) : wanted != null && !relics.contains(wanted);
            if (ok) {
                facts.add("Asked for a town whose Wanted piece is " + ("placed".equals(mode) ? "the first relic placed by hand" : "no relic") + ": " + wanted + " (" + tries + " ids drawn).");
                return id;
            }
        }
        facts.add("No town id in 20000 gave the asked Wanted piece; a random one is used.");
        return UUID.randomUUID();
    }

    private static CompletableFuture<Void> headless(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        if (plugin == null || home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
        }
        MuseumInteriorLayout layout = MuseumInteriorLayout.current();
        MuseumPlanGenerator.Plan plan = layout.plan();
        List<Pick> slots = picksOf(plan, "relics");
        UUID townId = chooseTown(home, slots, facts);
        UUID owner = UUID.randomUUID();
        SimpleItemContainer pack = new SimpleItemContainer((short) 54);
        SimpleItemContainer strangerPack = new SimpleItemContainer((short) 4);
        MuseumDonations.PackDonor member = new MuseumDonations.PackDonor(owner, "SliceCheck", pack);
        MuseumDonations.PackDonor stranger = new MuseumDonations.PackDonor(UUID.randomUUID(), "Stranger", strangerPack);
        int[] blockOnlyPosed = new int[1];
        // Two more members' packs for the race. They share the owner's id: what matters is two packs acting at once.
        SimpleItemContainer racePackA = new SimpleItemContainer((short) 18);
        SimpleItemContainer racePackB = new SimpleItemContainer((short) 18);
        MuseumDonations.PackDonor racerA = new MuseumDonations.PackDonor(owner, "RacerA", racePackA);
        MuseumDonations.PackDonor racerB = new MuseumDonations.PackDonor(owner, "RacerB", racePackB);
        World[] interiorBox = new World[1];
        int[] rewardGold = new int[1];
        int[] bounty = new int[1];
        List<String> bountyKeys = new java.util.concurrent.CopyOnWriteArrayList<>();
        int[] total = new int[1];
        List<Pick> ways = new ArrayList<>();
        MuseumSeat[] spareItem = new MuseumSeat[2];
        List<String> crateExpected = new ArrayList<>();
        return CompletableFuture.supplyAsync(() -> {
            require(MuseumService.available(), "setup", "the Museum pack is not loaded");
            require(!plan.isEmpty(), "layout", "this server has no generated plan (no room file was read)");
            require(slots.size() >= 9, "layout", "the relics wing has only " + slots.size() + " seats in the plan");
            MuseumWing wing = MuseumCatalog.current().wing("relics");
            require(wing != null, "catalog", "the relics wing did not load");
            require(PersistentWorldSupport.shouldPersistWorldData(home), "setup", "the default world does not save town data");
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = new TownRecord(townId, owner, home.getName(), 4096, 128, 4096, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Slice Fixture");
            tm.putTown(town);
            facts.add("Layout version " + layout.layoutVersion() + ", plan " + plan.signature() + ", " + plan.rooms().size() + " rooms, " + layout.modules().size()
                + " modules, " + plan.mounts().size() + " mounts, " + slots.size() + " relic seats in " + slots.get(0).seat().roomId() + ".");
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
                Pick carriedOnly = slots.get(8);
                pack.addItemStack(new ItemStack(carriedOnly.itemId(), 1));
                member.hold(null);
                return useAt(interiorBox[0], member, carriedOnly.cell()[0], carriedOnly.cell()[1], carriedOnly.cell()[2]);
            })
            .thenCompose(notHeld -> {
                Pick carriedOnly = slots.get(8);
                require(notHeld.kind() == MuseumDonations.Kind.EMPTY && member.count(carriedOnly.itemId()) == 1, "in the pack, not in the hand",
                    "a relic carried but not held got " + notHeld.kind() + " and " + member.count(carriedOnly.itemId()) + " are left in the pack");
                // Something else in the hand (the spare copy of the first relic): the mount takes neither.
                member.hold(slots.get(0).itemId());
                return useAt(interiorBox[0], member, carriedOnly.cell()[0], carriedOnly.cell()[1], carriedOnly.cell()[2]);
            })
            .thenCompose(otherInHand -> {
                Pick carriedOnly = slots.get(8);
                require(otherInHand.kind() == MuseumDonations.Kind.REFUSED
                        && member.count(carriedOnly.itemId()) == 1 && member.count(slots.get(0).itemId()) == 1,
                    "another find in the hand", "a mount used with another find in the hand got " + otherInHand.kind() + " " + otherInHand.detail());
                member.hold(null);
                facts.add("Three relics placed from the hand on their Find Squares through the mount handler; a duplicate, a stranger, an empty hand, a relic carried in the pack but not held, and another find held at that relic's mount changed nothing.");
                return count(home, interiorBox[0], townId, 3, "after placing");
            })
            .thenCompose(line -> {
                facts.add(line);
                return MuseumInteriorService.reconcile(home, interiorBox[0], townId);
            })
            .thenCompose(result -> {
                require(result.spawned() == 0 && result.removed() == 0, "make it match", "a museum that was right got " + result);
                return MuseumInteriorService.checkContext(home, interiorBox[0], townId);
            })
            .thenCompose(context -> CompletableFuture.supplyAsync(() -> {
                blockOnlyPosed[0] = posedBlockSeats(context, Set.of("relics"));
                return firstOfEveryWay(context, Set.of("relics"));
            }, interiorBox[0]))
            .thenCompose(first -> {
                // One exhibit of every way of showing the real rooms have, each pressed on its own mount, hatch or gate.
                for (java.util.Map.Entry<String, MuseumSeat> entry : first.entrySet()) {
                    if (entry.getKey().equals("item#2")) {
                        spareItem[0] = entry.getValue();
                    } else if (entry.getKey().equals("item#3")) {
                        spareItem[1] = entry.getValue();
                    } else {
                        ways.add(new Pick(entry.getValue(), useCell(plan, entry.getValue()), entry.getKey()));
                    }
                }
                Set<String> have = new java.util.TreeSet<>();
                for (Pick pick : ways) {
                    have.add(pick.way());
                }
                for (String needed : List.of(MuseumShows.ITEM, MuseumShows.POSED, MuseumShows.BLOCK, MuseumShows.STAGE, MuseumShows.FIGURE, "swimmer", "walker", MuseumShows.SPECIMEN)) {
                    if (MuseumShows.BLOCK.equals(needed) && !have.contains(needed) && blockOnlyPosed[0] > 0) {
                        // m2-tests5: every free exhibit that would stand as a real block has a pose entry and is an item display.
                        facts.add("No free exhibit stands as a real block: all " + blockOnlyPosed[0] + " that would are shown as item displays by their pose entries, so the block way was not placed here.");
                        continue;
                    }
                    require(have.contains(needed), "ways", "no room of this museum has a free exhibit shown as " + needed + " (found " + have + ")");
                }
                require(spareItem[0] != null && spareItem[1] != null, "ways", "the plan has fewer than three exhibits shown as items");
                CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
                for (Pick pick : ways) {
                    chain = chain.thenCompose(ignored -> {
                        pack.addItemStack(new ItemStack(pick.itemId(), 1));
                        member.hold(pick.itemId());
                        return useAt(interiorBox[0], member, pick.cell()[0], pick.cell()[1], pick.cell()[2]);
                    }).thenAccept(result -> require(result.kind() == MuseumDonations.Kind.DONATED && result.donated().equals(List.of(pick.itemId())),
                        "way " + pick.way(), pick + " got " + result.kind() + " " + result.donated() + " " + result.detail()));
                }
                return chain;
            })
            .thenCompose(ignored -> {
                member.hold(null);
                total[0] = 3 + ways.size();
                return count(home, interiorBox[0], townId, total[0], "after one exhibit of every way of showing");
            })
            .thenCompose(line -> {
                List<String> said = new ArrayList<>();
                for (Pick pick : ways) {
                    said.add(pick.toString());
                }
                facts.add("Every way of showing took its exhibit from the hand in a real room: " + String.join("; ", said) + ". " + line);
                // Break the museum on purpose: the item display taken away, a twin stood on the posed weapon's seat and a
                // stray on an item seat nothing was given for.
                return CompletableFuture.supplyAsync(() -> {
                    World interior = interiorBox[0];
                    MuseumSeat item = null;
                    MuseumSeat posed = null;
                    for (Pick pick : ways) {
                        item = MuseumShows.ITEM.equals(pick.way()) ? pick.seat() : item;
                        posed = MuseumShows.POSED.equals(pick.way()) ? pick.seat() : posed;
                    }
                    int removed = 0;
                    for (MuseumDisplayService.Display display : MuseumDisplayService.displays(interior)) {
                        if (Math.abs(display.x() - item.x()) + Math.abs(display.y() - item.y()) + Math.abs(display.z() - item.z()) < 0.05) {
                            removed += MuseumDisplayService.remove(interior, display.id()) ? 1 : 0;
                        }
                    }
                    require(removed == 1, "make it match", "the item display of " + item.key() + " was not found to take away (" + removed + ")");
                    require(MuseumDisplayService.spawn(interior, posed.itemId(), new Vector3d(posed.x(), posed.y(), posed.z()), 0f) != null, "make it match", "no twin could be spawned");
                    require(MuseumDisplayService.spawn(interior, spareItem[0].itemId(), new Vector3d(spareItem[0].x(), spareItem[0].y(), spareItem[0].z()), 0f) != null,
                        "make it match", "no stray could be spawned");
                    return null;
                }, interiorBox[0]);
            })
            .thenCompose(ignored -> MuseumInteriorService.reconcile(home, interiorBox[0], townId))
            .thenCompose(result -> {
                require(result.spawned() >= 1 && result.removed() >= 2, "make it match", "a broken museum got " + result);
                facts.add("A museum broken on purpose (one item display removed, a twin on the posed seat, a stray on an empty item seat) was repaired by the one reconcile: " + result + ".");
                return count(home, interiorBox[0], townId, total[0], "after repair");
            })
            .thenCompose(line -> MuseumInteriorService.reconcile(home, interiorBox[0], townId))
            .thenCompose(result -> {
                require(result.spawned() == 0 && result.removed() == 0, "make it match", "a second reconcile after the repair got " + result);
                // The Prep Desk, with a mixed pack: two relics, one find for every wing that still lacks one, next to
                // the spare copy of a relic already shown, the relic carried earlier and whatever rewards came in.
                pack.addItemStack(new ItemStack(slots.get(5).itemId(), 1));
                pack.addItemStack(new ItemStack(slots.get(6).itemId(), 1));
                return MuseumInteriorService.shownKeys(home, townId);
            })
            .thenCompose(shown -> {
                Set<String> wingsFed = new java.util.HashSet<>(Set.of("relics"));
                for (MuseumSeat seat : plan.seats()) {
                    MuseumWing wing = seat.itemId() == null ? null : MuseumCatalog.current().wing(seat.wingId());
                    // A figure piece and a living exhibit are left to their own step above: the pack gives one plain find a wing.
                    if (wing != null && wing.has(seat.itemId()) && !shown.contains(seat.key()) && member.count(seat.itemId()) == 0
                        && (MuseumShows.ITEM.equals(seat.show()) || MuseumShows.POSED.equals(seat.show()) || MuseumShows.BLOCK.equals(seat.show()))
                        && com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(seat.itemId()) != null && wingsFed.add(seat.wingId())) {
                        pack.addItemStack(new ItemStack(seat.itemId(), 1));
                    }
                }
                // What the desk must take: everything carried that the record lacks and that has a seat.
                for (MuseumSeat seat : plan.seats()) {
                    MuseumWing wing = seat.itemId() == null ? null : MuseumCatalog.current().wing(seat.wingId());
                    if (wing != null && wing.has(seat.itemId()) && !shown.contains(seat.key()) && member.count(seat.itemId()) > 0) {
                        crateExpected.add(seat.itemId());
                    }
                }
                return crate(interiorBox[0], member);
            })
            .thenCompose(crate -> {
                require(crate.kind() == MuseumDonations.Kind.DONATED && Set.copyOf(crate.donated()).equals(Set.copyOf(crateExpected)) && crate.donated().size() == crateExpected.size(),
                    "prep desk", crate.kind() + " took " + crate.donated() + ", expected " + crateExpected + " (" + crate.detail() + ")");
                require(crateExpected.size() >= 3, "prep desk", "the mixed pack held only " + crateExpected);
                require(member.count(slots.get(0).itemId()) == 1, "prep desk", "the desk took a relic the Museum already shows");
                total[0] += crateExpected.size();
                return crate(interiorBox[0], stranger);
            })
            .thenCompose(outsider -> {
                require(outsider.kind() == MuseumDonations.Kind.REFUSED && stranger.count(slots.get(3).itemId()) == 1, "prep desk", "a stranger's desk use got " + outsider.kind());
                // Every reward step reached is marked paid exactly when its items exist, and the gold in the pack is
                // the gold of those steps, less the one coin the desk put on show.
                return CompletableFuture.supplyAsync(() -> {
                    TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
                    TownMuseum museum = town.getMuseum();
                    int gold = 0;
                    for (MuseumWing wing : MuseumCatalog.current().wings()) {
                        int donated = MuseumPolicy.donatedCount(museum, wing);
                        for (MuseumWing.Reward reward : wing.rewards()) {
                            int size = wing.exhibits().size();
                            boolean reached = (reward.due(donated, size) || (size > 0 && donated >= size)) && MuseumService.rewardItemsExist(reward);
                            boolean paid = museum.wing(wing.id()).paid(reward.paidStep());
                            require(reached == paid, "rewards", "step " + reward.paidStep() + " of " + wing.id() + " is " + (paid ? "" : "not ") + "marked paid with " + donated + " donated");
                            gold += paid ? reward.goldCoins() : 0;
                        }
                        // Museum 2: a set that became whole is paid once too (settle marks it, the donation pays it).
                        for (MuseumWing.ExhibitSet set : wing.sets()) {
                            boolean whole = !wing.exhibitsOf(set.id()).isEmpty();
                            for (MuseumWing.Exhibit member0 : wing.exhibitsOf(set.id())) {
                                whole &= MuseumPolicy.shown(museum, wing, member0.itemId());
                            }
                            boolean paidSet = museum.wing(wing.id()).paidSet(set.id());
                            require(whole == paidSet, "rewards", "set " + set.id() + " of " + wing.id() + " is " + (paidSet ? "" : "not ") + "marked paid and is " + (whole ? "" : "not ") + "whole");
                            gold += paidSet && set.reward() != null ? set.reward().goldCoins() : 0;
                        }
                    }
                    // m2-box6: the week's Wanted piece, when the donor placed it, paid its bounty into the same pack.
                    // Read the claim from the record and the bounty from the settings, never assume none was paid.
                    bounty[0] = 0;
                    for (String key : museum.wantedClaimKeys()) {
                        int colon = key.indexOf(':');
                        TownMuseum.Donation donation = colon < 0 ? null : museum.donation(key.substring(0, colon), key.substring(colon + 1));
                        if (donation != null && member.name().equals(donation.donor())) {
                            bounty[0] += MuseumSettings.wantedBountyGold();
                            bountyKeys.add(key);
                        }
                    }
                    return gold + bounty[0];
                }, home);
            })
            .thenCompose(gold -> {
                String coin = com.hexvane.aetherhaven.economy.GoldCoinPayment.coinItemId();
                int paid = member.count(coin);
                int onShow = crateExpected.contains(coin) ? 1 : 0;
                require(gold > 0 && paid == gold - onShow, "rewards", "the donor holds " + paid + " gold coins, the reward steps paid and the Wanted bounty "
                    + bountyKeys + " give " + gold + " (bounty " + bounty[0] + ") and " + onShow + " coin went on show");
                rewardGold[0] = gold;
                return count(home, interiorBox[0], townId, total[0], "after the Prep Desk");
            })
            .thenCompose(line -> {
                facts.add("The Prep Desk took everything carried that the Museum lacked (" + crateExpected.size() + " finds: " + crateExpected + "), each to its own seat, and left the spare copy; a stranger's use changed nothing; every reward step reached is marked paid once (" + rewardGold[0] + " gold in all, of which "
                    + bounty[0] + " the Wanted bounty for " + (bountyKeys.isEmpty() ? "no piece placed here" : bountyKeys) + "). " + line);
                // Two members use the same empty mount at the same moment, each carrying the relic.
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
                return count(home, interiorBox[0], townId, total[0], "after two members used one mount at once");
            })
            .thenCompose(line -> {
                facts.add("Two members used one empty mount at the same moment: one relic went on show, the other stayed in its pack. " + line);
                return MuseumInteriorService.census(home, interiorBox[0], townId);
            })
            .thenCompose(census -> CompletableFuture.runAsync(() -> {
                AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).saveToDisk();
                try {
                    Files.createDirectories(marker().getParent());
                    Files.writeString(marker(), townId + "\n" + total[0] + "\n" + census.shown());
                } catch (IOException e) {
                    throw new IllegalStateException("save: " + e);
                }
                facts.add("Town " + townId + " saved for the restart check.");
            }, home));
    }

    private static CompletableFuture<MuseumDonations.Result> crate(World interior, MuseumDonations.Donor donor) {
        return CompletableFuture.supplyAsync(() -> MuseumDonations.useCrate(interior, donor), interior).thenCompose(future -> future);
    }

    /** Takes the pick's exhibit into the hand (whether or not the pack has one) and uses its mount's cell. */
    private static CompletableFuture<MuseumDonations.Result> use(World interior, MuseumDonations.PackDonor donor, Pick pick) {
        donor.hold(pick.itemId());
        return useAt(interior, donor, pick.cell()[0], pick.cell()[1], pick.cell()[2]);
    }

    private static CompletableFuture<MuseumDonations.Result> useAt(World interior, MuseumDonations.Donor donor, int x, int y, int z) {
        return CompletableFuture.supplyAsync(() -> MuseumDonations.useDisplay(interior, donor, x, y, z), interior)
            .thenCompose(future -> future);
    }

    private static CompletableFuture<Void> pause(long millis) {
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS));
    }

    /**
     * Counts what the real rooms show against the town record, way by way ({@link MuseumInteriorService#census}):
     * wakes the recorded boxes, waits for stored entities, never spawns. An entity just added may need a few ticks,
     * so a wrong reading is read again for up to six seconds. Fails unless exactly {@code expected} exhibits are in
     * the record, every one has a seat, and every way shows what the record asks of it.
     */
    private static CompletableFuture<String> count(World home, World interior, UUID townId, int expected, String when) {
        return count(home, interior, townId, expected, when, System.currentTimeMillis() + 6000);
    }

    private static CompletableFuture<String> count(World home, World interior, UUID townId, int expected, String when, long deadline) {
        return MuseumInteriorService.census(home, interior, townId).thenCompose(census -> {
            boolean right = census.records() == expected && census.seated() == expected && census.wrong().isEmpty();
            if (!right && census.records() == expected && System.currentTimeMillis() < deadline) {
                return pause(300).thenCompose(ignored -> count(home, interior, townId, expected, when, deadline));
            }
            require(right, "count " + when, "expected " + expected + " exhibits on show in " + interior.getName() + ": " + census.line());
            return CompletableFuture.completedFuture("Counted " + when + ": " + census.line() + ".");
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

    /**
     * A player: outside, go in; inside, hold a find and use its mount, for two relics and then one exhibit of every
     * way of showing. The eight are also named with their cells, for a block press by packet.
     */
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
            MuseumPlanGenerator.Plan plan = MuseumInteriorLayout.current().plan();
            List<Pick> slots = picksOf(plan, "relics");
            ItemContainer inventory = InventoryComponent.getCombined(store, player, InventoryComponent.EVERYTHING);
            InventoryComponent.Hotbar hotbar = store.getComponent(player, InventoryComponent.Hotbar.getComponentType());
            UUID townId = MuseumInteriorService.townIdOf(world);
            World home = townId == null ? null : MuseumInteriorService.homeOf(townId);
            if (slots.size() < 4 || inventory == null || hotbar == null || home == null) {
                report.accept(PREFIX + "FAIL at setup: no relic seats, no pack, no hotbar or no home world.");
                return;
            }
            // The caller's real hand: the active hotbar slot, exactly what a block Use is given. Nothing is taken
            // from anywhere else, so every donation below is a find that was put into that hand first.
            ItemContainer hand = hotbar.getInventory();
            short handSlot = (short) Math.max(0, hotbar.getActiveSlot());
            MuseumDonations.Donor donor = new MuseumDonations.PlayerDonor(player, playerRef, hand, handSlot);
            intoHand(hand, handSlot, inventory, slots.get(0).itemId());
            MuseumDonations.useDisplay(world, donor, slots.get(0).cell()[0], slots.get(0).cell()[1], slots.get(0).cell()[2])
                .thenCompose(first -> CompletableFuture.supplyAsync(() -> {
                    intoHand(hand, handSlot, inventory, slots.get(1).itemId());
                    return MuseumDonations.useDisplay(world, donor, slots.get(1).cell()[0], slots.get(1).cell()[1], slots.get(1).cell()[2]);
                }, world)
                    .thenCompose(future -> future)
                    .thenAccept(second -> report.accept(PREFIX + "player USE. " + playerRef.getUsername() + " used two Find Squares in "
                        + world.getName() + " (town " + townId + "): " + first.kind() + ", " + second.kind() + ".")))
                .thenCompose(ignored -> MuseumInteriorService.checkContext(home, world, townId))
                .thenCompose(context -> CompletableFuture.supplyAsync(() -> firstOfEveryWay(context, Set.of("relics")), world))
                .thenCompose(first -> {
                    // Then one exhibit of every way of showing, from the hand, on its real mount.
                    CompletableFuture<List<String>> chain = CompletableFuture.completedFuture(new ArrayList<>());
                    for (java.util.Map.Entry<String, MuseumSeat> entry : first.entrySet()) {
                        if (entry.getKey().startsWith("item#")) {
                            continue;
                        }
                        Pick pick = new Pick(entry.getValue(), useCell(plan, entry.getValue()), entry.getKey());
                        chain = chain.thenCompose(said -> CompletableFuture.supplyAsync(() -> {
                            intoHand(hand, handSlot, inventory, pick.itemId());
                            return MuseumDonations.useDisplay(world, donor, pick.cell()[0], pick.cell()[1], pick.cell()[2]);
                        }, world).thenCompose(future -> future).thenApply(result -> {
                            said.add(pick + " " + result.kind());
                            return said;
                        }));
                    }
                    return chain.thenAccept(said -> report.accept(PREFIX + "player WAYS. " + String.join("; ", said) + "."));
                })
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                    // Something else in the hand and the wanted relic only in the pack: the mount may take neither.
                    intoHand(hand, handSlot, inventory, slots.get(3).itemId());
                    inventory.addItemStack(new ItemStack(slots.get(2).itemId(), 1));
                    return MuseumDonations.useDisplay(world, donor, slots.get(2).cell()[0], slots.get(2).cell()[1], slots.get(2).cell()[2]);
                }, world).thenCompose(future -> future))
                .thenCompose(result -> MuseumInteriorService.census(home, world, townId).thenAccept(census -> report.accept(PREFIX + "player HAND RULE. With "
                    + slots.get(3).itemId() + " in the hand and " + slots.get(2).itemId() + " only in the pack, that relic's mount answered " + result.kind() + " (" + result.detail()
                    + "); still carried: " + donor.count(slots.get(2).itemId()) + " and " + donor.count(slots.get(3).itemId()) + ". " + census.line() + ".")))
                .exceptionally(error -> {
                    report.accept(PREFIX + "FAIL at player use: " + root(error));
                    return null;
                });
        }, world);
    }

    /**
     * {@code /ah test museumwalk} (m2-glue2), console or player, with a town id or inside the galleries: names one free
     * exhibit of every way of showing with the item to hold, the cell to press and a cell to stand on, for a visitor
     * (or a headless player) who presses the real blocks. It changes nothing.
     */
    static final class Walk extends AbstractAsyncCommand {
        Walk() {
            super("museumwalk", "Walk-in Museum: name one free exhibit of every way of showing, its item, its cell and where to stand");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            World world = ctx.isPlayer() && ctx.senderAsPlayerRef() != null && ctx.senderAsPlayerRef().isValid()
                ? ctx.senderAsPlayerRef().getStore().getExternalData().getWorld() : null;
            UUID townId = world == null ? null : MuseumInteriorService.townIdOf(world);
            World home = townId == null ? null : MuseumInteriorService.homeOf(townId);
            if (world == null || townId == null || home == null) {
                report.accept("Museum walk: FAIL run it as a player standing inside a town's galleries.");
                return CompletableFuture.completedFuture(null);
            }
            return MuseumInteriorService.checkContext(home, world, townId).thenCompose(context -> CompletableFuture.runAsync(() -> {
                MuseumPlanGenerator.Plan plan = context.plan();
                List<String> said = new ArrayList<>();
                for (java.util.Map.Entry<String, MuseumSeat> entry : firstOfEveryWay(context, Set.of()).entrySet()) {
                    if (entry.getKey().startsWith("item#")) {
                        continue;
                    }
                    MuseumSeat seat = entry.getValue();
                    int[] cell = useCell(plan, seat);
                    int[] stand = null;
                    for (int[] step : new int[][] {{0, 1}, {1, 0}, {0, -1}, {-1, 0}, {0, 2}, {2, 0}, {0, -2}, {-2, 0}}) {
                        for (int dy = 0; dy >= -2 && stand == null; dy--) {
                            int x = cell[0] + step[0], y = cell[1] + dy, z = cell[2] + step[1];
                            if ("Empty".equals(blockIdAt(world, x, y, z)) && "Empty".equals(blockIdAt(world, x, y + 1, z)) && !"Empty".equals(blockIdAt(world, x, y - 1, z))) {
                                stand = new int[] {x, y, z};
                            }
                        }
                        if (stand != null) {
                            break;
                        }
                    }
                    said.add(entry.getKey() + "|" + seat.itemId() + "|" + cell[0] + " " + cell[1] + " " + cell[2] + "|"
                        + (stand == null ? "none" : stand[0] + " " + stand[1] + " " + stand[2]) + "|" + seat.roomId() + "|" + blockIdAt(world, cell[0], cell[1], cell[2]));
                }
                report.accept("Museum walk: WAYS " + String.join("; ", said));
            }, world));
        }
    }

    /** {@code /ah test museumsliceafter}: after a restart, the kept interior still shows exactly the town record. */
    static final class After extends AbstractAsyncCommand {
        After() {
            super("museumsliceafter", "Walk-in Museum: after a restart, count what the kept galleries show without spawning anything");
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
            String shownBefore;
            try {
                String[] lines = Files.readString(marker()).trim().split("\\R");
                townId = UUID.fromString(lines[0].trim());
                expected = lines.length > 1 ? Integer.parseInt(lines[1].trim()) : 3;
                shownBefore = lines.length > 2 ? lines[2].trim() : "";
            } catch (IOException | RuntimeException e) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no fixture marker from museumslice (" + e + ")"));
            }
            if (plugin == null || home == null) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
            }
            String name = MuseumInteriorService.worldName(townId);
            return CompletableFuture.supplyAsync(() -> {
                TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
                require(town != null, "town", "the fixture town " + townId + " is not in the saved towns of " + home.getName());
                Set<String> shown = MuseumInteriorService.shownKeysNow(home, townId);
                require(expected > 0 && shown.size() == expected, "town", "the saved town record shows " + shown.size() + " exhibits, expected " + expected);
                return shown;
            }, home).thenCompose(shown -> {
                World already = Universe.get().getWorld(name);
                String how = already != null ? "was loaded by the server at start" : "was opened from the saved town record";
                CompletableFuture<World> world = already != null ? CompletableFuture.completedFuture(already)
                    : CompletableFuture.supplyAsync(() -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)), home)
                        .thenCompose(open -> open);
                return world.thenCompose(interior -> {
                    require(MuseumInteriorService.homeOf(townId) == home, "interior", "the interior does not lead back to its town's world");
                    return MuseumInteriorService.census(home, interior, townId).thenCompose(first -> {
                        // What stood before the restart is read before anything reconciles. A posed weapon and a figure
                        // come back as plain entities and are stood up again by the Door's reconcile (m2-glue, eight
                        // ways restart check), so the by-way count is compared after one reconcile, and a second one
                        // must find nothing to do.
                        return MuseumInteriorService.reconcile(home, interior, townId)
                            .thenCompose(result -> count(home, interior, townId, expected, "after the restart and the Door's reconcile (" + result + ")"))
                            .thenCompose(line -> MuseumInteriorService.reconcile(home, interior, townId).thenCompose(again -> {
                                require(again.spawned() == 0 && again.removed() == 0, "restart", "a second reconcile after the restart got " + again);
                                return MuseumInteriorService.census(home, interior, townId).thenApply(last -> {
                                    require(shownBefore.isEmpty() || shownBefore.equals(String.valueOf(last.shown())), "restart",
                                        "shown by way before the restart " + shownBefore + ", after it " + last.shown());
                                    return "The interior " + how + ". Read before any reconcile: shown by way " + first.shown()
                                        + (first.wrong().isEmpty() ? " (already right)" : " (not yet right: " + first.wrong() + ")") + ". " + line
                                        + " A second reconcile did nothing; shown by way is what it was before the restart.";
                                });
                            }));
                    });
                });
            });
        }
    }

    // ============================================================================================ Museum 2: mounts
    // /ah test museummounts and museummountsafter: the four ways of m2-mounts (item, posed, block, stage) and the
    // placing rules, on two stub rooms this check builds itself far from the galleries (m2-plan's generator and the
    // real rooms are other roles' work). The plan it publishes for the run is taken back at the end.

    /**
     * The yaw a posed sword must have on a hanger whose facing gives {@code facingYaw}: plus the yaw of the exhibit
     * editor's Level 2 entry for that sword on the hanger when there is one (it replaces the kind's pose whole), else
     * plus the kind's own pose.yaw for the Sword family.
     */
    static float posedYaw(double facingYaw, String itemId) {
        MuseumPoses.Entry entry = MuseumPoses.entry("sword_hanger", itemId);
        MuseumFixtureKind kind = MuseumFixtureKinds.of("sword_hanger");
        double pose = entry != null ? entry.yaw() : kind == null ? 0 : kind.poseFor("Sword").yaw();
        return (float) ((((facingYaw + pose) % 360.0) + 360.0) % 360.0);
    }

    /**
     * m2-tests5: whether a stub seat that would stand as a real block is shown as an item display instead, read from
     * the Poses data and not from the engine: it has a Level 2 entry for (its mount's kind, its exhibit's item id).
     */
    private static boolean posedBlockSeat(MuseumMount mount, MuseumSeat seat) {
        return MuseumPoses.entry(mount.kind(), seat.itemId()) != null;
    }

    /**
     * m2-tests5, interior thread. A seat of the block way as it must stand: with no Level 2 entry, its real block
     * {@code block} in its cell and no display on it; with one, an item display without a model carrying the block's
     * item (the exhibit's when the block is no item) over an EMPTY cell. Returns whether it stood as an item display.
     */
    private static boolean blockSeatStands(World interior, Stub stub, String name, String block, String what) {
        MuseumMount mount = stub.mount(name);
        MuseumSeat seat = mount.seats().get(0);
        int[] cell = com.hexvane.aetherhaven.museum.show.ShowBlock.cellOf(stub.plan(), seat);
        String now = blockIdAt(interior, cell);
        MuseumDisplayService.Display display = displayOn(interior, seat);
        require(block != null, what, "no block stands for " + seat.itemId() + " on this server");
        if (!posedBlockSeat(mount, seat)) {
            require(block.equals(now), what, "the cell over the " + what + " holds " + now + ", wanted the real block " + block
                + " (no pose entry for " + mount.kind() + " / " + seat.itemId() + ")");
            require(display == null, what, "a display stands on the " + what + " beside its real block: " + display);
            return false;
        }
        String carried = com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(block) != null ? block : seat.itemId();
        require("Empty".equals(now) || com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY.getId().equals(now), what,
            "the pose entry for " + mount.kind() + " / " + seat.itemId() + " shows it as an item display, but the cell over the " + what + " holds " + now);
        require(display != null && !display.model() && carried.equals(display.itemId()), what,
            "the pose entry for " + mount.kind() + " / " + seat.itemId() + " wants an item display of " + carried + " without a model on the seat, found " + display);
        return true;
    }

    static final String MOUNTS_PREFIX = "Museum mounts check: ";
    static final String MOUNTS_AFTER_PREFIX = "Museum mounts restart check: ";
    private static final List<String> STUB_FACINGS = List.of("south", "east", "north", "west");
    /** A vanilla block that carries the tag SubType=Planter: the P14 control for what our Planter Bed must carry. */
    private static final String STUB_PLANTER = "Furniture_Human_Ruins_Planter";

    private static Path mountsMarker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-mounts-fixture.txt");
    }

    /** A stub room: a bare floor. {@code rotation} quarter turns, as the generator turns a room. */
    private record StubRoom(String id, String wing, int rotation, int ox, int oy, int oz) {
        int[] cell(int x, int y, int z) {
            int[] turned = MuseumPlanGenerator.turnCell(rotation, x, z);
            return new int[] {ox + turned[0], oy + y, oz + turned[1]};
        }

        String facing(String asBuilt) {
            return MuseumPlanGenerator.turnFacing(rotation, asBuilt);
        }

        int[] box() {
            int[] a = cell(0, 0, 0);
            int[] b = cell(14, 7, 12);
            return new int[] {Math.min(a[0], b[0]), a[1], Math.min(a[2], b[2]), Math.max(a[0], b[0]), b[1], Math.max(a[2], b[2])};
        }
    }

    /** What the stub is made of: the plan, its boxes and the named seats the check speaks about. */
    private record Stub(MuseumPlanGenerator.Plan plan, List<int[]> boxes, java.util.Map<String, MuseumMount> mounts, List<String> relics) {
        MuseumMount mount(String name) {
            return mounts.get(name);
        }

        MuseumSeat seat(String name, int index) {
            return mounts.get(name).seats().get(index);
        }
    }

    private static MuseumSeat stubSeat(
        StubRoom room, String mountId, int number, String item, String show, int[] anchor, String worldFacing, double right, double up, double front
    ) {
        int turn = STUB_FACINGS.indexOf(worldFacing);
        int[] rightWay = MuseumPlanGenerator.turnCell(turn, 1, 0);
        int[] frontWay = MuseumPlanGenerator.turnCell(turn, 0, 1);
        double x = anchor[0] + 0.5 + right * rightWay[0] + front * frontWay[0];
        double z = anchor[2] + 0.5 + right * rightWay[1] + front * frontWay[1];
        return new MuseumSeat(room.id(), mountId, null, number, room.wing(), item, List.of(), null, show, x, anchor[1] + up, z,
            MuseumPlanGenerator.yawDegrees(worldFacing, 0), 0);
    }

    /** One stub mount: the kind's own cells and seat points, turned with its room. {@code show} null = the kind's own way. */
    private static MuseumMount stubMount(StubRoom room, String id, String kindId, int x, int z, List<String> items, String show, double[][] points) {
        MuseumFixtureKind kind = MuseumFixtureKinds.of(kindId);
        require(kind != null, "stub", "no fixture kind " + kindId);
        int[] anchor = room.cell(x, 1, z);
        String facing = room.facing("south");
        int turn = STUB_FACINGS.indexOf(facing);
        List<int[]> cells = new ArrayList<>();
        for (int[] cell : kind.cells()) {
            int[] rightWay = MuseumPlanGenerator.turnCell(turn, 1, 0);
            cells.add(new int[] {anchor[0] + cell[0] * rightWay[0], anchor[1] + cell[1], anchor[2] + cell[0] * rightWay[1]});
        }
        List<MuseumSeat> seats = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            double[] point = points != null ? points[index] : kind.seats().get(Math.min(index, kind.seats().size() - 1)).point();
            String way = show != null ? show : kind.show();
            // m2-tests5: the plan's seat loop adds a Level 2 offset (fixture frame, turned with the mount); the stub
            // does the same, so ShowBlock.cellOf(plan, seat) finds the cell a real plan would have.
            MuseumPoses.Entry level2 = MuseumPoses.offsetsSeat(way) ? MuseumPoses.entry(kindId, items.get(index)) : null;
            if (level2 != null) {
                double[] e = level2.offset();
                point = new double[] {point[0] + e[0], point[1] + e[1], point[2] + e[2]};
            }
            seats.add(stubSeat(room, id, index, items.get(index), way, anchor, facing, point[0], point[1], point[2]));
        }
        return new MuseumMount(room.id(), id, room.wing(), anchor[0], anchor[1], anchor[2], kindId, facing, cells, List.of(), 0, null, null, seats);
    }

    private static List<String> exhibitIds(String wingId) {
        MuseumWing wing = MuseumCatalog.current().wing(wingId);
        List<String> ids = new ArrayList<>();
        if (wing != null) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                ids.add(exhibit.itemId());
            }
        }
        return ids;
    }

    /** The stub plan. The same on every call for one catalogue, so the restart check builds it again. */
    private static Stub stub() {
        List<String> relics = exhibitIds("relics");
        List<String> notes = exhibitIds("library");
        require(relics.size() >= 9, "stub", "the relics wing has only " + relics.size() + " exhibits");
        MuseumWing armoury = MuseumCatalog.current().wing("armoury");
        require(armoury != null && armoury.has("Weapon_Sword_Crude") && armoury.has("Weapon_Sword_Copper") && armoury.has("Weapon_Shield_Wood"),
            "stub", "the armoury wing lacks the crude sword, the copper sword or the wood shield");
        require(exhibitIds("flora").contains("Plant_Flower_Common_Red") && exhibitIds("minerals").contains("Ore_Copper"), "stub", "flora or minerals lack the stub exhibits");
        StubRoom relicRoom = new StubRoom("stub_relics", "relics", 0, 400, 130, 400);
        StubRoom armsRoom = new StubRoom("stub_arms", "armoury", 0, 400, 130, 420);
        StubRoom armsTurned = new StubRoom("stub_arms_turned", "armoury", 1, 440, 130, 420);
        StubRoom floraRoom = new StubRoom("stub_flora", "flora", 0, 400, 130, 440);
        StubRoom seamRoom = new StubRoom("stub_seam", "minerals", 0, 420, 130, 440);
        StubRoom readingRoom = new StubRoom("stub_reading", "library", 0, 440, 130, 440);
        java.util.Map<String, MuseumMount> mounts = new java.util.LinkedHashMap<>();
        // A mantel of seven seats: four above, three on the shelf, half a block apart (the art role's file will say where).
        double[][] seven = {{-0.25, 1.6, 0}, {0.25, 1.6, 0}, {0.75, 1.6, 0}, {1.25, 1.6, 0}, {0.0, 1.05, 0}, {0.5, 1.05, 0}, {1.0, 1.05, 0}};
        mounts.put("mantel", stubMount(relicRoom, "mantel", "keepsake_mantel", 2, 2, relics.subList(0, 7), null, seven));
        mounts.put("find", stubMount(relicRoom, "find", "find_square", 6, 2, List.of(relics.get(8)), null, null));
        mounts.put("hanger", stubMount(armsRoom, "hanger", "sword_hanger", 2, 2, List.of("Weapon_Sword_Crude"), null, new double[][] {{0, 0.3, 0.2}}));
        mounts.put("hanger_turned", stubMount(armsTurned, "hanger_turned", "sword_hanger", 2, 2, List.of("Weapon_Sword_Copper"), null, new double[][] {{0, 0.3, 0.2}}));
        // museum.posedFixtures off is the plan handing a posed kind over as its fallback way: here the seat says item.
        mounts.put("boss_fallback", stubMount(armsRoom, "boss_fallback", "shield_boss", 6, 2, List.of("Weapon_Shield_Wood"), MuseumShows.ITEM, new double[][] {{0, 1.0, 0.2}}));
        mounts.put("bed", stubMount(floraRoom, "bed", "planter_bed", 2, 2, List.of("Plant_Flower_Common_Red"), null, null));
        mounts.put("seam", stubMount(seamRoom, "seam", "seam_frame", 2, 2, List.of("Ore_Copper"), null, null));
        if (notes.size() >= 2) {
            mounts.put("shelf", stubMount(readingRoom, "shelf", "series_shelf", 2, 2, notes.subList(0, 2), null, null));
        }
        MuseumFixtureKind packKind = packKind();
        if (packKind != null) {
            mounts.put("pack", stubMount(relicRoom, "pack", packKind.kind(), 10, 2, List.of(relics.get(7)), null, null));
        }
        List<MuseumPlanGenerator.Room> rooms = new ArrayList<>();
        List<int[]> boxes = new ArrayList<>();
        int order = 0;
        for (StubRoom room : List.of(relicRoom, armsRoom, armsTurned, floraRoom, seamRoom, readingRoom)) {
            int[] box = room.box();
            boxes.add(box);
            rooms.add(new MuseumPlanGenerator.Room(room.id(), room.wing(), "aetherhaven_museum.wing." + room.wing() + ".name", null, order += 10, "town",
                "stub", 1, true, room.rotation(), room.ox(), room.oy(), room.oz(), box, room.cell(1, 1, 6), List.of()));
        }
        MuseumPlanGenerator.Plan plan = new MuseumPlanGenerator.Plan(rooms, new ArrayList<>(mounts.values()), List.of(), List.of(), List.of(), List.of(), "stub-of-m2-mounts");
        return new Stub(plan, boxes, mounts, relics);
    }

    /** m2-tests5: the up part of the first seat point in a kind file of this jar (a resource path), or NaN. */
    private static double seatUpIn(String source) {
        if (source == null) {
            return Double.NaN;
        }
        try (java.io.InputStream in = MuseumSliceCheck.class.getClassLoader().getResourceAsStream(source)) {
            if (in == null) {
                return Double.NaN;
            }
            com.google.gson.JsonObject json = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            return json.getAsJsonArray("seats").get(0).getAsJsonObject().getAsJsonArray("point").get(1).getAsDouble();
        } catch (Exception unreadable) {
            return Double.NaN;
        }
    }

    /** A fixture kind that came from a pack and not from this mod's jar (proof P4), or null when no pack ships one. */
    private static MuseumFixtureKind packKind() {
        for (MuseumFixtureKind kind : MuseumFixtureKinds.all()) {
            if (kind.kind().startsWith("m2stub_") && MuseumFixtureKinds.sourceOf(kind.kind()) != null) {
                return kind;
            }
        }
        return null;
    }

    private static String blockIdAt(World world, int x, int y, int z) {
        var type = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type == null ? "(not in memory)" : type.getId();
    }

    private static String blockIdAt(World world, int[] cell) {
        return blockIdAt(world, cell[0], cell[1], cell[2]);
    }

    /** Interior thread. Lays the stub: a floor under every mount and the kind's empty block in every anchor. */
    private static int layStub(World world, Stub stub) {
        MuseumGalleryRetention.markEdited(world);
        String floor = null;
        for (String candidate : List.of("Rock_Marble_Brick", "Rock_Stone", "Soil_Dirt")) {
            if (com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getIndex(candidate) >= 0) {
                floor = candidate;
                break;
            }
        }
        require(floor != null, "stub", "no floor block of this game was found");
        int written = 0;
        for (MuseumMount mount : stub.plan().mounts()) {
            MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
            for (int dx = -1; dx <= 2; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(world, mount.x() + dx, mount.y() - 1, mount.z() + dz, floor, 0)) {
                        written++;
                    }
                }
            }
            require(com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getIndex(kind.block()) >= 0, "stub",
                "the block " + kind.block() + " of kind " + kind.kind() + " is not in this game");
            MuseumFixtures.place(world, kind.block(), 0, mount.x(), mount.y(), mount.z(), kind.blocks());
            require(kind.block().equals(blockIdAt(world, mount.x(), mount.y(), mount.z())), "stub",
                "mount " + mount.key() + " holds " + blockIdAt(world, mount.x(), mount.y(), mount.z()) + " after it was laid, wanted " + kind.block());
            written++;
        }
        return written;
    }

    private static List<int[]> stubCells(Stub stub) {
        List<int[]> cells = new ArrayList<>();
        for (int[] box : stub.boxes()) {
            cells.addAll(MuseumDisplayService.sectionCells(box[0], box[1], box[2], box[3], box[4], box[5]));
        }
        return cells;
    }

    private static CompletableFuture<com.hexvane.aetherhaven.museum.show.MuseumShow.Context> context(World home, World interior, UUID townId, Stub stub) {
        return CompletableFuture.supplyAsync(() -> {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
            require(town != null, "town", "the fixture town is gone");
            return new com.hexvane.aetherhaven.museum.show.MuseumShow.Context(townId, interior, stub.plan(), town.getMuseum().snapshot(), stub.boxes(), null);
        }, home);
    }

    /** Interior thread. What each of the four ways shows in the world right now, counted from entities and blocks. */
    private static String counts(com.hexvane.aetherhaven.museum.show.MuseumShow.Context context) {
        java.util.Map<String, Integer> all = MuseumShows.count(context);
        return "item " + all.get(MuseumShows.ITEM) + ", posed " + all.get(MuseumShows.POSED) + ", block " + all.get(MuseumShows.BLOCK) + ", stage " + all.get(MuseumShows.STAGE);
    }

    private static MuseumDisplayService.Display displayOn(World interior, MuseumSeat seat) {
        for (MuseumDisplayService.Display display : MuseumDisplayService.displays(interior)) {
            if (Math.abs(display.x() - seat.x()) + Math.abs(display.y() - seat.y()) + Math.abs(display.z() - seat.z()) < 0.05) {
                return display;
            }
        }
        return null;
    }

    private static CompletableFuture<MuseumDonations.Result> place(World interior, MuseumDonations.PackDonor donor, SimpleItemContainer pack, String itemId, int[] cell) {
        pack.addItemStack(new ItemStack(itemId, 1));
        donor.hold(itemId);
        return useAt(interior, donor, cell[0], cell[1], cell[2]);
    }

    /** {@code /ah test museummounts}: see the block comment above. */
    static final class Mounts extends AbstractAsyncCommand {
        Mounts() {
            super("museummounts", "Museum 2 mounts: place on stub mounts through the display handler and count entities and blocks");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            List<String> facts = new ArrayList<>();
            MuseumPlanGenerator.Plan before = MuseumPlanGenerator.current();
            return run(facts).orTimeout(150, TimeUnit.SECONDS).handle((done, error) -> {
                MuseumPlanGenerator.publish(before);
                report.accept(error == null
                    ? MOUNTS_PREFIX + "PASS. " + String.join(" ", facts)
                    : MOUNTS_PREFIX + "FAIL at " + root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }

        private static CompletableFuture<Void> run(List<String> facts) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            World home = Universe.get().getDefaultWorld();
            if (plugin == null || home == null) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
            }
            UUID townId = UUID.randomUUID();
            UUID owner = UUID.randomUUID();
            SimpleItemContainer pack = new SimpleItemContainer((short) 54);
            SimpleItemContainer packA = new SimpleItemContainer((short) 9);
            SimpleItemContainer packB = new SimpleItemContainer((short) 9);
            MuseumDonations.PackDonor member = new MuseumDonations.PackDonor(owner, "MountsCheck", pack);
            MuseumDonations.PackDonor racerA = new MuseumDonations.PackDonor(owner, "RacerA", packA);
            MuseumDonations.PackDonor racerB = new MuseumDonations.PackDonor(owner, "RacerB", packB);
            World[] box = new World[1];
            Stub[] stubBox = new Stub[1];
            ItemStack[] raceStacks = new ItemStack[2];
            return CompletableFuture.supplyAsync(() -> {
                require(MuseumService.available(), "setup", "the Museum pack is not loaded");
                require(PersistentWorldSupport.shouldPersistWorldData(home), "setup", "the default world does not save town data");
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                TownRecord town = new TownRecord(townId, owner, home.getName(), 6144, 128, 6144, 1, 1, System.currentTimeMillis());
                town.setDisplayName("Museum Mounts Fixture");
                tm.putTown(town);
                // P4: kinds read from Fixtures/*.json over the Java constants.
                List<String> fromFiles = new ArrayList<>();
                for (MuseumFixtureKind kind : MuseumFixtureKinds.all()) {
                    if (MuseumFixtureKinds.sourceOf(kind.kind()) != null) {
                        fromFiles.add(kind.kind());
                    }
                }
                MuseumFixtureKind plinth = MuseumFixtureKinds.of("plinth");
                // m2-tests5: the seat height is read from the very file sourceOf names (the exhibit editor saves
                // seat points there), not written here, so a retuned plinth still proves the file wins.
                double plinthUp = seatUpIn(MuseumFixtureKinds.sourceOf("plinth"));
                require(plinth != null && MuseumFixtureKinds.sourceOf("plinth") != null && !Double.isNaN(plinthUp) && Math.abs(plinth.seats().get(0).point()[1] - plinthUp) < 1e-9 && "item".equals(plinth.show()),
                    "P4", "the legacy kind plinth was not read from its file (source " + MuseumFixtureKinds.sourceOf("plinth") + ", seat up there " + plinthUp
                        + ", loaded " + (plinth == null ? null : plinth.seats().get(0).point()[1]) + ")");
                MuseumFixtureKind hanger = MuseumFixtureKinds.of("sword_hanger");
                require(hanger != null && hanger.cells().size() == 2, "P4", "the core kind sword_hanger lost its cells");
                MuseumFixtureKind pack0 = packKind();
                facts.add("P4: " + MuseumFixtureKinds.all().size() + " fixture kinds, " + fromFiles.size() + " read from Fixtures files " + fromFiles
                    + " (plinth's seat point " + plinthUp + " comes from its file " + MuseumFixtureKinds.sourceOf("plinth") + ")"
                    + (pack0 == null ? "; no pack kind is installed in this run." : "; pack kind " + pack0.kind() + " read from " + MuseumFixtureKinds.sourceOf(pack0.kind()) + "."));
                return town;
            }, home)
                .thenCompose(town -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
                .thenCompose(interior -> {
                    box[0] = interior;
                    stubBox[0] = stub();
                    return MuseumDisplayService.wake(interior, stubCells(stubBox[0]));
                })
                .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                    int written = layStub(box[0], stubBox[0]);
                    MuseumPlanGenerator.publish(stubBox[0].plan());
                    facts.add("Stub: " + stubBox[0].plan().rooms().size() + " bare rooms far from the galleries (one a quarter turn on), " + stubBox[0].plan().mounts().size()
                        + " mounts laid as real blocks (" + written + " block writes) in " + box[0].getName() + ".");
                    return null;
                }, box[0]))
                // ---- seven from the hand on one mount, the eighth refused
                .thenCompose(ignored -> {
                    Stub stub = stubBox[0];
                    MuseumMount mantel = stub.mount("mantel");
                    CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
                    for (int index = 0; index < 7; index++) {
                        int seat = index;
                        // Every cell of the mount is the same Use target: the anchor, then its other cells in turn.
                        int[] cell = mantel.cells().get(index % mantel.cells().size());
                        chain = chain.thenCompose(none -> place(box[0], member, pack, stub.relics().get(seat), cell)).thenAccept(result ->
                            require(result.kind() == MuseumDonations.Kind.DONATED, "seven on one mount", "piece " + (seat + 1) + " got " + result.kind() + " " + result.detail()));
                    }
                    return chain;
                })
                .thenCompose(ignored -> place(box[0], member, pack, stubBox[0].relics().get(7), stubBox[0].mount("mantel").cells().get(0)))
                .thenCompose(eighth -> {
                    String item = stubBox[0].relics().get(7);
                    require(eighth.kind() == MuseumDonations.Kind.REFUSED && eighth.detail().contains("does not belong on") && member.count(item) == 1,
                        "the eighth", "got " + eighth.kind() + " " + eighth.detail() + " and " + member.count(item) + " left in the pack");
                    pack.removeItemStack(new ItemStack(item, 1));
                    member.hold(null);
                    facts.add("Seven relics went from the hand onto one mount of seven seats (the held item picked the seat; four different cells of the mount were used); the eighth was refused and stayed in the hand: " + eighth.detail() + ".");
                    return useAt(box[0], member, stubBox[0].mount("mantel").x(), stubBox[0].mount("mantel").y(), stubBox[0].mount("mantel").z());
                })
                .thenCompose(emptyHand -> {
                    require(emptyHand.kind() == MuseumDonations.Kind.SHOWN || emptyHand.kind() == MuseumDonations.Kind.EMPTY, "empty hand", "got " + emptyHand.kind() + " " + emptyHand.detail());
                    // ---- two donors, one mount, the same tick
                    return CompletableFuture.supplyAsync(() -> {
                        MuseumMount hanger = stubBox[0].mount("hanger");
                        packA.addItemStack(new ItemStack("Weapon_Sword_Crude", 1));
                        packB.addItemStack(new ItemStack("Weapon_Sword_Crude", 1));
                        raceStacks[0] = packA.getItemStack((short) 0);
                        raceStacks[1] = packB.getItemStack((short) 0);
                        racerA.hold("Weapon_Sword_Crude");
                        racerB.hold("Weapon_Sword_Crude");
                        CompletableFuture<MuseumDonations.Result> a = MuseumDonations.useDisplay(box[0], racerA, hanger.x(), hanger.y(), hanger.z());
                        CompletableFuture<MuseumDonations.Result> b = MuseumDonations.useDisplay(box[0], racerB, hanger.x(), hanger.y() + 1, hanger.z());
                        return a.thenCombine(b, (first, second) -> List.of(first, second));
                    }, box[0]).thenCompose(pair -> pair);
                })
                .thenCompose(pair -> {
                    long donated = pair.stream().filter(result -> result.kind() == MuseumDonations.Kind.DONATED).count();
                    int left = racerA.count("Weapon_Sword_Crude") + racerB.count("Weapon_Sword_Crude");
                    require(donated == 1 && left == 1, "two at once", donated + " of two placings went through and " + left + " swords are left ("
                        + pair.get(0).kind() + " " + pair.get(0).detail() + "; " + pair.get(1).kind() + " " + pair.get(1).detail() + ")");
                    boolean aLost = racerA.count("Weapon_Sword_Crude") == 1;
                    ItemStack now = (aLost ? packA : packB).getItemStack((short) 0);
                    boolean same = now == raceStacks[aLost ? 0 : 1];
                    require(same, "two at once", "the loser's hand holds another stack object than before");
                    facts.add("Two donors used one mount in the same tick of the interior (one on its anchor, one on its upper cell): one sword was placed, the other donor got "
                        + pair.get(aLost ? 0 : 1).kind() + " and still holds the same stack object.");
                    // ---- the turned room, the fallback way, the block and stage ways
                    return place(box[0], member, pack, "Weapon_Sword_Copper", stubBox[0].mount("hanger_turned").cells().get(0));
                })
                .thenCompose(turned -> {
                    require(turned.kind() == MuseumDonations.Kind.DONATED, "turned hanger", turned.kind() + " " + turned.detail());
                    return place(box[0], member, pack, "Weapon_Shield_Wood", stubBox[0].mount("boss_fallback").cells().get(0));
                })
                .thenCompose(fallback -> {
                    require(fallback.kind() == MuseumDonations.Kind.DONATED, "fallback way", fallback.kind() + " " + fallback.detail());
                    return place(box[0], member, pack, stubBox[0].relics().get(8), stubBox[0].mount("find").cells().get(0));
                })
                .thenCompose(find -> {
                    require(find.kind() == MuseumDonations.Kind.DONATED, "find square", find.kind() + " " + find.detail());
                    return place(box[0], member, pack, "Ore_Copper", stubBox[0].mount("seam").cells().get(0));
                })
                .thenCompose(seam -> {
                    require(seam.kind() == MuseumDonations.Kind.DONATED, "seam frame", seam.kind() + " " + seam.detail());
                    return place(box[0], member, pack, "Plant_Flower_Common_Red", stubBox[0].mount("bed").cells().get(0));
                })
                .thenCompose(bed -> {
                    require(bed.kind() == MuseumDonations.Kind.DONATED, "planter bed", bed.kind() + " " + bed.detail());
                    MuseumMount shelf = stubBox[0].mount("shelf");
                    if (shelf == null) {
                        return CompletableFuture.completedFuture(null);
                    }
                    return place(box[0], member, pack, shelf.seats().get(0).itemId(), shelf.cells().get(0)).thenCompose(first -> {
                        require(first.kind() == MuseumDonations.Kind.DONATED, "series shelf", first.kind() + " " + first.detail());
                        String one = blockIdAt(box[0], shelf.x(), shelf.y(), shelf.z());
                        return place(box[0], member, pack, shelf.seats().get(1).itemId(), shelf.cells().get(1)).thenApply(second -> {
                            require(second.kind() == MuseumDonations.Kind.DONATED, "series shelf", second.kind() + " " + second.detail());
                            return one;
                        });
                    });
                })
                .thenCompose(shelfOne -> {
                    MuseumMount pack0 = stubBox[0].mount("pack");
                    CompletableFuture<MuseumDonations.Result> packed = pack0 == null ? CompletableFuture.completedFuture(null)
                        : place(box[0], member, pack, pack0.seats().get(0).itemId(), pack0.cells().get(0));
                    return packed.thenCompose(result -> {
                        if (pack0 != null) {
                            require(result.kind() == MuseumDonations.Kind.DONATED, "P4 pack kind", result.kind() + " " + result.detail());
                            facts.add("P4: a mount of the pack's kind " + pack0.kind() + " (block " + MuseumFixtureKinds.of(pack0.kind()).block() + ") took a donation from the hand.");
                        }
                        return context(home, box[0], townId, stubBox[0]).thenCompose(context -> CompletableFuture.supplyAsync(() -> {
                            World interior = box[0];
                            Stub stub = stubBox[0];
                            // Real things, read from the world.
                            MuseumDisplayService.Display straight = displayOn(interior, stub.seat("hanger", 0));
                            MuseumDisplayService.Display turnedOne = displayOn(interior, stub.seat("hanger_turned", 0));
                            require(straight != null && straight.model() && turnedOne != null && turnedOne.model(), "posed", "a posed sword has no entity or no model: " + straight + " / " + turnedOne);
                            // The yaw is the mount's facing in its room plus the kind's own pose.yaw for the item's family
                            // (the art role's number, read from Fixtures/sword_hanger.json), never a number written here.
                            // m2-tests5: a Level 2 entry for the sword on the hanger replaces that pose (posedYaw).
                            float wantStraight = posedYaw(180.0, "Weapon_Sword_Crude");
                            float wantTurned = posedYaw(270.0, "Weapon_Sword_Copper");
                            require(Math.abs(straight.yawDegrees() - wantStraight) < 0.5f && Math.abs(turnedOne.yawDegrees() - wantTurned) < 0.5f, "posed yaw",
                                "unturned " + straight.yawDegrees() + " (wanted " + wantStraight + "), turned " + turnedOne.yawDegrees() + " (wanted " + wantTurned + ")");
                            MuseumDisplayService.Display shield = displayOn(interior, stub.seat("boss_fallback", 0));
                            require(shield != null && !shield.model(), "fallback way", "the shield of the fallback seat is " + shield);
                            facts.add("Posed: the crude sword in the unturned room stands at yaw " + straight.yawDegrees() + ", the copper sword in the room a quarter turn on at yaw "
                                + turnedOne.yawDegrees() + ", both carrying a model built from the item's own model file. museum.posedFixtures off is the plan giving the seat as 'item': the shield on such a seat is a plain item display with no model.");
                            // m2-tests5: each of the three block-way seats (the relic, a block item on the posed Find Square;
                            // the ore; the flower) stands as its real block with no pose entry for its (kind, item), and as an
                            // item display over an empty cell with one (MuseumDisplayService.wayOf, editor Level 2).
                            MuseumMount find = stub.mount("find");
                            String relicBlock = MuseumDisplayService.blockOf("relics", stub.relics().get(8), stub.relics().get(8));
                            boolean findAsItem = blockSeatStands(interior, stub, "find", relicBlock, "find square");
                            require("Aetherhaven_Museum_Find_Square_Flagged".equals(blockIdAt(interior, find.x(), find.y(), find.z())), "stage", "the find square is " + blockIdAt(interior, find.x(), find.y(), find.z()));
                            MuseumMount seam = stub.mount("seam");
                            int[] oreCell = com.hexvane.aetherhaven.museum.show.ShowBlock.cellOf(stub.plan(), seam.seats().get(0));
                            boolean seamAsItem = blockSeatStands(interior, stub, "seam", "Ore_Copper_Stone", "seam frame");
                            require("Aetherhaven_Museum_Seam_Frame_Lit".equals(blockIdAt(interior, seam.x(), seam.y(), seam.z())),
                                "seam frame", "ore cell " + blockIdAt(interior, oreCell) + ", frame " + blockIdAt(interior, seam.x(), seam.y(), seam.z()));
                            MuseumMount bed = stub.mount("bed");
                            int[] plantCell = com.hexvane.aetherhaven.museum.show.ShowBlock.cellOf(stub.plan(), bed.seats().get(0));
                            boolean bedAsItem = blockSeatStands(interior, stub, "bed", "Plant_Flower_Common_Red", "planter bed");
                            int asItems = (findAsItem ? 1 : 0) + (seamAsItem ? 1 : 0) + (bedAsItem ? 1 : 0);
                            MuseumMount shelf = stub.mount("shelf");
                            String shelfNow = shelf == null ? null : blockIdAt(interior, shelf.x(), shelf.y(), shelf.z());
                            require(shelf == null || ("Aetherhaven_Museum_Series_Shelf_1".equals(shelfOne) && "Aetherhaven_Museum_Series_Shelf_2".equals(shelfNow)), "series shelf", "after one note " + shelfOne + ", after two " + shelfNow);
                            facts.add("Block and stage: block-way seats " + (3 - asItems) + " shown as real blocks (no pose entry), " + asItems + " as item displays over an empty cell (a pose entry). The relic (a block item on a posed kind) "
                                + (findAsItem ? "is an item display of " + relicBlock : "stands as its real block " + relicBlock) + " over the Find Square, whose own block is now ..._Flagged; the ore "
                                + (seamAsItem ? "is an item display of Ore_Copper_Stone" : "is " + blockIdAt(interior, oreCell)) + " over a Seam Frame that is now ..._Lit; the flower "
                                + (bedAsItem ? "is an item display" : "is a real " + blockIdAt(interior, plantCell)) + " over the Planter Bed"
                                + (shelf == null ? "." : "; the Series Shelf read ..._1 after one note and ..._2 after two, with no entity made for a note."));
                            String all = counts(context);
                            int notes = shelf == null ? 0 : 2;
                            int packed0 = pack0 == null ? 0 : 1;
                            require(MuseumShows.count(context).get(MuseumShows.ITEM) == 8 + packed0 + asItems && MuseumShows.count(context).get(MuseumShows.POSED) == 2
                                && MuseumShows.count(context).get(MuseumShows.BLOCK) == 3 - asItems && MuseumShows.count(context).get(MuseumShows.STAGE) == 2 + (notes > 0 ? 1 : 0), "counts",
                                all + " (wanted item " + (8 + packed0 + asItems) + ", posed 2, block " + (3 - asItems) + ", stage " + (2 + (notes > 0 ? 1 : 0)) + ")");
                            facts.add("Counted in the world: " + all + ".");
                            // Idempotent: a full reconcile of a room that is right does nothing.
                            com.hexvane.aetherhaven.museum.show.MuseumShow.Result again = MuseumShows.reconcile(context);
                            require(again.spawned() == 0 && again.removed() == 0, "idempotent", "a full reconcile of a right room did " + again);
                            // Break it: a posed sword comes back as its bare item (what a reload does), an item display is
                            // gone, a stray stands in a room, the ore is dug out and the frame's lamp is dark again.
                            MuseumDisplayService.remove(interior, straight.id());
                            MuseumSeat hangerSeat = stub.seat("hanger", 0);
                            MuseumDisplayService.spawn(interior, "Weapon_Sword_Crude", new Vector3d(hangerSeat.x(), hangerSeat.y(), hangerSeat.z()), (float) Math.PI);
                            MuseumDisplayService.remove(interior, displayOn(interior, stub.seat("mantel", 0)).id());
                            MuseumDisplayService.spawn(interior, stub.relics().get(7), new Vector3d(find.x() + 2.5, find.y() + 0.2, find.z() + 0.5), 0f);
                            if (seamAsItem) {
                                // m2-tests5: the ore stands as an item display by its pose entry: that display is what goes.
                                MuseumDisplayService.remove(interior, displayOn(interior, seam.seats().get(0)).id());
                            } else {
                                com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockEmpty(interior, oreCell[0], oreCell[1], oreCell[2], 0);
                            }
                            MuseumFixtures.place(interior, "Aetherhaven_Museum_Seam_Frame", 0, seam.x(), seam.y(), seam.z(), MuseumFixtureKinds.of("seam_frame").blocks());
                            com.hexvane.aetherhaven.museum.show.MuseumShow.Result repaired = MuseumShows.reconcile(context);
                            require(repaired.spawned() == 4 && repaired.removed() == 2, "repair", "a broken room got " + repaired + " (wanted 4 made: sword, relic, ore, lamp; 2 removed: the bare sword, the stray)");
                            require(counts(context).equals(all), "repair", "after the repair: " + counts(context) + ", before: " + all);
                            MuseumDisplayService.Display back = displayOn(interior, hangerSeat);
                            require(back != null && back.model(), "repair", "the sword put back is " + back);
                            blockSeatStands(interior, stub, "seam", "Ore_Copper_Stone", "seam frame after the repair");
                            facts.add("Reconcile: a second full pass changed nothing; a room broken on purpose (a posed sword standing as its bare item without a model, as after a reload; one item display gone; one stray; "
                                + (seamAsItem ? "the ore's item display gone" : "the ore dug out") + "; the lamp dark) was repaired with "
                                + repaired.spawned() + " made and " + repaired.removed() + " removed, and counts again " + counts(context) + ".");
                            // P14, the part that needs no water: a neighbour is placed and broken beside the flower and the
                            // cells round it are set ticking, so its support is asked again.
                            String floor = blockIdAt(interior, bed.x(), bed.y() - 1, bed.z());
                            // The control: the same flower, written the same way, on a real Soil_Dirt block two cells along.
                            com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(interior, plantCell[0] + 2, plantCell[1] - 1, plantCell[2], "Soil_Dirt", 0);
                            com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(interior, plantCell[0] + 2, plantCell[1], plantCell[2], "Plant_Flower_Common_Red", 0);
                            // The second control: the same flower on a vanilla planter, a block that carries SubType=Planter.
                            if (com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getIndex(STUB_PLANTER) >= 0) {
                                com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(interior, plantCell[0] - 2, plantCell[1] - 2, plantCell[2], floor, 0);
                                com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(interior, plantCell[0] - 2, plantCell[1] - 1, plantCell[2], STUB_PLANTER, 0);
                                com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(interior, plantCell[0] - 2, plantCell[1], plantCell[2], "Plant_Flower_Common_Red", 0);
                            }
                            for (int side : new int[] {-1, 1}) {
                                com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(interior, plantCell[0] + side, plantCell[1], plantCell[2], floor,
                                    com.hexvane.aetherhaven.construction.ConstructionPasteOps.SET_BLOCK_SETTINGS_PLACE);
                                com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.performBlockUpdate(interior, plantCell[0] + 2 * side, plantCell[1], plantCell[2]);
                            }
                            com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.performBlockUpdate(interior, plantCell[0], plantCell[1], plantCell[2]);
                            return plantCell;
                        }, box[0]));
                    });
                })
                .thenCompose(plantCell -> CompletableFuture.supplyAsync(() -> plantCell, CompletableFuture.delayedExecutor(3, TimeUnit.SECONDS)))
                .thenCompose(plantCell -> CompletableFuture.supplyAsync(() -> {
                    World interior = box[0];
                    for (int side : new int[] {-1, 1}) {
                        com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.breakBlock(interior, plantCell[0] + side, plantCell[1], plantCell[2],
                            com.hexvane.aetherhaven.construction.ConstructionPasteOps.SET_BLOCK_SETTINGS_PLACE);
                        com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.performBlockUpdate(interior, plantCell[0] + 2 * side, plantCell[1], plantCell[2]);
                    }
                    com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.performBlockUpdate(interior, plantCell[0], plantCell[1], plantCell[2]);
                    return plantCell;
                }, box[0]))
                .thenCompose(plantCell -> CompletableFuture.supplyAsync(() -> plantCell, CompletableFuture.delayedExecutor(3, TimeUnit.SECONDS)))
                // Six seconds have passed with nobody near the stub rooms: their entities may have gone to storage. The
                // rule of every reconcile holds for this check too: wake the rooms and let them settle first, or a
                // display still in storage gets a twin.
                .thenCompose(plantCell -> MuseumDisplayService.wake(box[0], stubCells(stubBox[0]))
                    .thenCompose(woken -> MuseumDisplayService.settle(box[0], -1, 8000))
                    .thenCompose(settled -> context(home, box[0], townId, stubBox[0])).thenCompose(context -> CompletableFuture.supplyAsync(() -> {
                    String now = blockIdAt(box[0], plantCell);
                    String control = blockIdAt(box[0], plantCell[0] + 2, plantCell[1], plantCell[2]);
                    String planter = blockIdAt(box[0], plantCell[0] - 2, plantCell[1], plantCell[2]);
                    String under = blockIdAt(box[0], plantCell[0] - 2, plantCell[1] - 1, plantCell[2]);
                    boolean stayed = "Plant_Flower_Common_Red".equals(now);
                    boolean bedAsItem = posedBlockSeat(stubBox[0].mount("bed"), stubBox[0].seat("bed", 0));
                    // Whatever the engine did to the flower, the record still has it: the reconcile stands it up again.
                    com.hexvane.aetherhaven.museum.show.MuseumShow.Result replanted = MuseumShows.reconcile(context);
                    // m2-tests5: with a pose entry the exhibit flower is an item display over an empty cell, before and after.
                    blockSeatStands(box[0], stubBox[0], "bed", "Plant_Flower_Common_Red", "planter bed after P14");
                    facts.add("P14 (the dry half): a block was placed on each side of the exhibit flower (between it and two control flowers), then broken, the cells round all three set ticking each time, 3 s waited after each. The flower over the stub Planter Bed (a block with no soil tag) reads "
                        + now + (bedAsItem ? " (it is an item display by its pose entry, so no block flower stands there to fall; only the two controls tested the engine)"
                            : stayed ? " (it stayed)" : " (IT DID NOT STAY: the engine asks the block under a flower for the tag Type=Soil or SubType=Planter)")
                        + "; the control flower on a real Soil_Dirt block reads " + control + "; the control flower on the vanilla planter " + under + " (tag SubType=Planter) reads " + planter
                        + ". The reconcile then did " + replanted + "; " + MuseumDisplayService.displays(box[0]).size() + " display entities are in memory at the end, "
                        + asleepSeats(box[0], context) + " of " + context.plan().seats().size() + " seats stand in a section carrying the NonTicking marker (left alone by the reconcile).");
                    return null;
                }, box[0])))
                // ---- an owed stack goes into the town record
                .thenCompose(ignored -> MuseumDonations.owe(home, townId, owner, List.of(new ItemStack("Weapon_Sword_Copper", 1).withDurability(7.0))))
                .thenCompose(saved -> CompletableFuture.runAsync(() -> {
                    TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                    TownMuseum museum = tm.getTown(townId).getMuseum();
                    require(saved == 1 && museum.owedCount(owner.toString()) == 1, "owed", saved + " saved, the record owes " + museum.owedCount(owner.toString()));
                    TownMuseum.Donation crude = museum.donation("armoury", "Weapon_Sword_Crude");
                    ItemStack given = crude == null ? null : MuseumStacks.decode(crude.stack());
                    require(given != null && "Weapon_Sword_Crude".equals(given.getItemId()) && given.getQuantity() == 1, "saved stack", "the record of the crude sword holds " + (crude == null ? null : crude.stack()));
                    tm.saveToDisk();
                    try {
                        Files.createDirectories(mountsMarker().getParent());
                        Files.writeString(mountsMarker(), townId + "\n" + owner);
                    } catch (IOException e) {
                        throw new IllegalStateException("save: " + e);
                    }
                    facts.add("Saved: each record holds the given stack as the engine writes it (the crude sword: " + crude.stack() + "); a stack owed to a donor who left (a copper sword at durability 7) is in the town record ("
                        + museum.owedCount(owner.toString()) + " owed). Town " + townId + " saved for museummountsafter.");
                }, home));
        }
    }

    /** World thread. How many seats of the plan stand in a section whose entities are parked (NonTicking marker). */
    private static int asleepSeats(World interior, com.hexvane.aetherhaven.museum.show.MuseumShow.Context context) {
        int asleep = 0;
        for (MuseumSeat seat : context.plan().seats()) {
            if (!MuseumDisplayService.entitiesAwake(interior, seat.x(), seat.y(), seat.z())) {
                asleep++;
            }
        }
        return asleep;
    }

    /** {@code /ah test museummountsafter}: after a restart in the same folder. */
    static final class MountsAfter extends AbstractAsyncCommand {
        MountsAfter() {
            super("museummountsafter", "Museum 2 mounts: after a restart, what came back by itself and what reconcile put back");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            List<String> facts = new ArrayList<>();
            MuseumPlanGenerator.Plan before = MuseumPlanGenerator.current();
            return run(facts).orTimeout(90, TimeUnit.SECONDS).handle((done, error) -> {
                MuseumPlanGenerator.publish(before);
                report.accept(error == null
                    ? MOUNTS_AFTER_PREFIX + "PASS. " + String.join(" ", facts)
                    : MOUNTS_AFTER_PREFIX + "FAIL at " + root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }

        private static CompletableFuture<Void> run(List<String> facts) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            World home = Universe.get().getDefaultWorld();
            UUID townId;
            UUID owner;
            try {
                String[] lines = Files.readString(mountsMarker()).trim().split("\\s+");
                townId = UUID.fromString(lines[0]);
                owner = UUID.fromString(lines[1]);
            } catch (IOException | RuntimeException e) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no fixture marker from museummounts (" + e + ")"));
            }
            if (plugin == null || home == null) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
            }
            String name = MuseumInteriorService.worldName(townId);
            World[] box = new World[1];
            Stub[] stubBox = new Stub[1];
            return CompletableFuture.supplyAsync(() -> {
                TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
                require(town != null, "town", "the fixture town " + townId + " is not in the saved towns");
                TownMuseum museum = town.getMuseum();
                List<String> owed = museum.snapshot().takeOwed(owner.toString());
                ItemStack stack = owed.size() == 1 ? MuseumStacks.decode(owed.get(0)) : null;
                require(stack != null && "Weapon_Sword_Copper".equals(stack.getItemId()) && Math.abs(stack.getDurability() - 7.0) < 1e-6 && museum.owedCount(owner.toString()) == 1, "owed",
                    "after the restart the record owes " + owed);
                facts.add("The owed stack survived the restart in the town record: " + owed.get(0) + " (still owed: the Door hands it over).");
                stubBox[0] = stub();
                return null;
            }, home).thenCompose(ignored -> {
                World already = Universe.get().getWorld(name);
                require(already != null || Universe.get().isWorldLoadable(name), "interior", "no world " + name + " on this server");
                return already != null ? CompletableFuture.completedFuture(already) : Universe.get().loadWorld(name);
            }).thenCompose(interior -> {
                box[0] = interior;
                MuseumPlanGenerator.publish(stubBox[0].plan());
                return MuseumDisplayService.wake(interior, stubCells(stubBox[0]));
            }).thenCompose(ignored -> MuseumDisplayService.settle(box[0], -1, 8000))
                .thenCompose(ignored -> context(home, box[0], townId, stubBox[0]))
                .thenCompose(context -> CompletableFuture.supplyAsync(() -> {
                    World interior = box[0];
                    Stub stub = stubBox[0];
                    int items = 0;
                    int bare = 0;
                    for (MuseumDisplayService.Display display : MuseumDisplayService.displays(interior)) {
                        items++;
                        if (!display.model()) {
                            bare++;
                        }
                    }
                    MuseumDisplayService.Display sword = displayOn(interior, stub.seat("hanger", 0));
                    MuseumDisplayService.Display turned = displayOn(interior, stub.seat("hanger_turned", 0));
                    require(sword != null && turned != null, "restart", "a posed sword's item entity did not come back: " + sword + " / " + turned);
                    // m2-tests5: a block-way seat with a pose entry stands as an item display (a display entity too).
                    int asItems = 0;
                    for (String mountName : List.of("find", "seam", "bed")) {
                        asItems += posedBlockSeat(stub.mount(mountName), stub.seat(mountName, 0)) ? 1 : 0;
                    }
                    // Review: one display per shown item or posed seat came back, never a twin (THE OPEN FINDING).
                    int expectedDisplays = 8 + (stub.mount("pack") == null ? 0 : 1) + 2 + asItems;
                    require(items == expectedDisplays, "twins", items + " display entities came back from disk for " + expectedDisplays + " shown item and posed seats");
                    String before = "Woken from disk, before any reconcile: " + items + " display entities in memory, " + bare + " of them without a model; the two posed swords came back as item entities at yaw "
                        + sword.yawDegrees() + " and " + turned.yawDegrees() + " with model " + sword.model() + " and " + turned.model() + "; blocks and states by themselves: " + counts(context) + ".";
                    com.hexvane.aetherhaven.museum.show.MuseumShow.Result result = MuseumShows.reconcile(context);
                    MuseumDisplayService.Display swordNow = displayOn(interior, stub.seat("hanger", 0));
                    MuseumDisplayService.Display turnedNow = displayOn(interior, stub.seat("hanger_turned", 0));
                    require(swordNow != null && swordNow.model() && turnedNow != null && turnedNow.model(), "restart", "after the reconcile the posed swords are " + swordNow + " / " + turnedNow);
                    require(Math.abs(swordNow.yawDegrees() - posedYaw(180.0, "Weapon_Sword_Crude")) < 0.5f && Math.abs(turnedNow.yawDegrees() - posedYaw(270.0, "Weapon_Sword_Copper")) < 0.5f,
                        "restart yaw", swordNow.yawDegrees() + " / " + turnedNow.yawDegrees());
                    java.util.Map<String, Integer> all = MuseumShows.count(context);
                    boolean shelf = stub.mount("shelf") != null;
                    int packed = stub.mount("pack") == null ? 0 : 1;
                    require(all.get(MuseumShows.ITEM) == 8 + packed + asItems && all.get(MuseumShows.POSED) == 2 && all.get(MuseumShows.BLOCK) == 3 - asItems && all.get(MuseumShows.STAGE) == 2 + (shelf ? 1 : 0),
                        "restart counts", counts(context) + " (wanted item " + (8 + packed + asItems) + ", posed 2, block " + (3 - asItems) + ", stage " + (2 + (shelf ? 1 : 0)) + ")");
                    String relicBlock = MuseumDisplayService.blockOf("relics", stub.relics().get(8), stub.relics().get(8));
                    blockSeatStands(interior, stub, "find", relicBlock, "find square after the restart");
                    blockSeatStands(interior, stub, "seam", "Ore_Copper_Stone", "seam frame after the restart");
                    blockSeatStands(interior, stub, "bed", "Plant_Flower_Common_Red", "planter bed after the restart");
                    com.hexvane.aetherhaven.museum.show.MuseumShow.Result again = MuseumShows.reconcile(context);
                    require(again.spawned() == 0 && again.removed() == 0, "restart idempotent", "a second reconcile did " + again);
                    facts.add(before + " The reconcile then did " + result + " (P9 was not run with a viewer; the fallback is built: a posed display found without its model is removed and stood up again) and the world counts "
                        + counts(context) + "; block-way seats " + (3 - asItems) + " shown as real blocks (no pose entry), " + asItems + " as item displays over an empty cell (a pose entry); the swords stand at yaw "
                        + swordNow.yawDegrees() + " and " + turnedNow.yawDegrees() + " with their models; a second reconcile changed nothing.");
                    return null;
                }, box[0]));
        }
    }
}
