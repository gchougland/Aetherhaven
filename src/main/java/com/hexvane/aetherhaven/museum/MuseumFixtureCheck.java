package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * {@code /ah test museumfixtures}: the fossil on the dais and the wing banners, proved on real blocks.
 *
 * <p>Console only, test servers only. Makes a fixture town in the default world and opens its interior, then:
 * donates the twelve relics one by one through {@link MuseumDonations#useDisplay} (the handler the display block's Use
 * calls) and reads the real block on the dais after each; reads both Relics banners once the wing is complete; writes
 * further donations straight into the town record (only the relic plinths can be donated by hand while the other
 * wings' displays are not wired) and calls {@link MuseumFixtures#refresh} for the higher stages; takes an exhibit back
 * out of the record to see a banner furl and the fossil step down; breaks the fixtures on purpose and refreshes.
 * {@code /ah test museumfixturesafter}, after a restart in the same folder, reads the blocks again without refreshing.
 */
final class MuseumFixtureCheck extends AbstractAsyncCommand {
    static final String PREFIX = "Museum fixtures check: ";
    static final String AFTER_PREFIX = "Museum fixtures restart check: ";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    MuseumFixtureCheck() {
        super("museumfixtures", "Walk-in Museum: the fossil stages and wing banners, read from the real blocks");
        setPermissionGroups("hytale:WorldEditor");
    }

    static Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-fixtures-fixture.txt");
    }

    static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }

    static Throwable root(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    static Consumer<String> reporter(CommandContext ctx) {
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
            report.accept(PREFIX + "run it from the server console; it makes its own fixture town.");
            return CompletableFuture.completedFuture(null);
        }
        List<String> facts = new ArrayList<>();
        return run(facts).orTimeout(180, TimeUnit.SECONDS).handle((done, error) -> {
            report.accept(error == null
                ? PREFIX + "PASS. " + String.join(" ", facts)
                : PREFIX + "FAIL at " + root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
            return null;
        });
    }

    /** One relic of the plan and the cell of its mount. */
    private record Relic(String itemId, int x, int y, int z) {}

    /** State shared along the chain. */
    private static final class Run {
        World home;
        World interior;
        UUID townId;
        UUID owner;
        MuseumInteriorLayout layout;
        /** m2-glue2: the relics' seats of the generated plan (the Find Squares of the Dig), each with the cell to press. */
        List<Relic> relics;
        MuseumDonations.PackDonor donor;
        int total;
        int lastStage = 1;
        final List<String> raisedByHand = new ArrayList<>();
        String otherWing;
        String written = "";
        String bannerLine = "";
        String takenBack;
        boolean relicsWhole;
    }

    /**
     * Home thread. What the galleries must show for a record under a generated plan: the count's stage, but never
     * below the fossil's stored high-water (a sticky piece never steps down), and a wing whose completed flag is set
     * keeps its banners. Under a fixed layout (no plan) this is {@link MuseumFixtures#want} unchanged.
     */
    static MuseumFixtures.Want shownWant(World home, UUID townId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownRecord town = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
        TownMuseum museum = town == null ? null : town.peekMuseum();
        MuseumFixtures.Want want = MuseumFixtures.want(museum, MuseumCatalog.current());
        if (museum == null || MuseumPlanGenerator.current().isEmpty()) {
            return want;
        }
        java.util.Set<String> complete = new java.util.HashSet<>(want.completeWings());
        for (var wing : museum.wings().entrySet()) {
            if (wing.getValue() != null && wing.getValue().completed()) {
                complete.add(wing.getKey());
            }
        }
        return new MuseumFixtures.Want(Math.max(want.stage(), Math.min(MuseumFixturePolicy.FOSSIL_STAGES, museum.stage(MuseumFixtures.FOSSIL_ID))),
            want.shown(), want.total(), java.util.Set.copyOf(complete));
    }

    /** The one way the galleries are made to match the record: the open's own reconcile (settle, snapshot, shows). */
    private static CompletableFuture<Void> refresh(World home, World interior, UUID townId) {
        if (MuseumPlanGenerator.current().isEmpty()) {
            return MuseumFixtures.refresh(home, interior, townId);
        }
        return MuseumInteriorService.reconcile(home, interior, townId).thenAccept(result -> {
            String error = MuseumInteriorService.SHOW_ERRORS.get(townId);
            require(error == null, "shows", "a show threw during the reconcile: " + error);
        });
    }

    private static CompletableFuture<Void> run(List<String> facts) {
        Run r = new Run();
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        r.home = Universe.get().getDefaultWorld();
        if (plugin == null || r.home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
        }
        r.layout = MuseumInteriorLayout.current();
        r.relics = new ArrayList<>();
        MuseumPlanGenerator.Plan plan = r.layout.plan();
        for (MuseumSeat seat : plan.seats()) {
            MuseumMount mount = seat.itemId() == null || seat.mountId() == null || !"relics".equals(seat.wingId()) ? null : plan.mount(seat.roomId(), seat.mountId());
            if (mount != null) {
                r.relics.add(new Relic(seat.itemId(), mount.x(), mount.y(), mount.z()));
            }
        }
        r.townId = UUID.randomUUID();
        r.owner = UUID.randomUUID();
        SimpleItemContainer pack = new SimpleItemContainer((short) 27);
        r.donor = new MuseumDonations.PackDonor(r.owner, "FixtureCheck", pack);
        return CompletableFuture.supplyAsync(() -> {
            require(MuseumService.available(), "setup", "the Museum pack is not loaded");
            require(!r.layout.standIn() && r.layout.fossilDais() != null, "layout", "no gallery layout with a fossil dais in this pack");
            MuseumCatalog catalog = MuseumCatalog.current();
            MuseumWing relics = catalog.wing("relics");
            // m2-plan REQUEST 2: seats are counted, not exhibits; a pack may add a relic that has no seat in this plan.
            require(relics != null && !r.relics.isEmpty() && r.relics.size() <= relics.exhibits().size(), "layout", "the relics wing has " + r.relics.size() + " seats in the plan");
            r.relicsWhole = r.relics.size() == relics.exhibits().size();
            r.total = catalog.totalExhibits();
            for (MuseumWing wing : catalog.wings()) {
                boolean hasRoom = false;
                for (MuseumPlanGenerator.Room room : plan.rooms()) {
                    hasRoom |= wing.id().equals(room.wingId()) && room.pack() == null;
                }
                if (!"relics".equals(wing.id()) && !wing.exhibits().isEmpty() && hasRoom && r.otherWing == null) {
                    r.otherWing = wing.id();
                }
            }
            require(r.otherWing != null, "catalog", "no wing besides the relics");
            require(BlockType.getAssetMap().getIndex(MuseumFixturePolicy.fossilBlock(5)) >= 0, "assets", "the fossil blocks are not in this game");
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(r.home, plugin);
            TownRecord town = new TownRecord(r.townId, r.owner, r.home.getName(), 4352, 128, 4352, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Fixtures Fixture");
            tm.putTown(town);
            facts.add("Catalog " + r.total + " exhibits, thresholds " + MuseumFixtures.thresholds() + " (stage 2 at "
                + MuseumFixturePolicy.neededFor(2, r.total, MuseumFixtures.thresholds()) + ", 3 at "
                + MuseumFixturePolicy.neededFor(3, r.total, MuseumFixtures.thresholds()) + ", 4 at "
                + MuseumFixturePolicy.neededFor(4, r.total, MuseumFixtures.thresholds()) + ", 5 at " + r.total + ").");
            return town;
        }, r.home)
            .thenCompose(town -> MuseumInteriorService.open(r.home, r.townId, new Transform(0.5, 130.0, 0.5)))
            .thenCompose(interior -> {
                r.interior = interior;
                // m2-glue2: banners are counted per ROOM (a wing may have two rooms: the Armoury, the Aquarium). Every
                // core room of a wing must carry two; a pack's room is read and reported, not failed (a pack may hang
                // none: the game copes, its wing then shows no banner). A room of no wing (the Receiving Room) has none.
                java.util.Map<String, Integer> perRoom = new java.util.TreeMap<>();
                java.util.Map<String, Integer> packRooms = new java.util.TreeMap<>();
                for (MuseumInteriorLayout.Module module : r.layout.modules()) {
                    if (module.wingId() == null) {
                        continue;
                    }
                    MuseumPlanGenerator.Room room = plan.room(module.id().startsWith("room_") ? module.id().substring(5) : module.id());
                    (room != null && room.pack() != null ? packRooms : perRoom).put(module.id(), 0);
                }
                for (MuseumFixtures.Banner banner : MuseumFixtures.banners(r.layout)) {
                    (packRooms.containsKey(banner.moduleId()) ? packRooms : perRoom).merge(banner.moduleId(), 1, Integer::sum);
                }
                require(!perRoom.isEmpty() && perRoom.values().stream().allMatch(n -> n == 2), "layout",
                    "every core room of a wing should have two banners by its doorway; found " + perRoom);
                r.bannerLine = perRoom.size() + " core rooms with two banners each" + (packRooms.isEmpty() ? "" : "; pack rooms " + packRooms);
                return expect(r, "on the first visit");
            })
            .thenCompose(line -> {
                facts.add("Banners: " + r.bannerLine + ".");
                facts.add(line);
                for (Relic slot : r.relics) {
                    pack.addItemStack(new ItemStack(slot.itemId(), 1));
                }
                return donateRelic(r, 0, facts);
            })
            .thenCompose(ignored -> logCount(r, MuseumFixturePolicy.logKey(2)))
            .thenCompose(logged -> {
                int stage2 = MuseumFixturePolicy.neededFor(2, r.total, MuseumFixtures.thresholds());
                if (stage2 > 0 && stage2 <= r.relics.size()) {
                    require(logged == 1, "town log", logged + " town log lines for the stage 2 mount, expected 1");
                    facts.add("The town log gained one line for the mount the donation raised.");
                }
                facts.add("By hand (display handler): stages reached " + r.raisedByHand + ".");
                return recordUpTo(r, 3);
            })
            .thenCompose(ignored -> refreshAndExpect(r, "with the record written to stage 3 (written straight into the record, then refresh)"))
            .thenCompose(line -> {
                facts.add(line);
                return recordUpTo(r, 4);
            })
            .thenCompose(ignored -> refreshAndExpect(r, "with the record written to stage 4 (written into the record)"))
            .thenCompose(line -> {
                facts.add(line);
                return recordUpTo(r, 5);
            })
            .thenCompose(ignored -> refreshAndExpect(r, "with everything written into the record"))
            .thenCompose(line -> {
                facts.add(line);
                return writtenPieces(r.interior, plan, true);
            })
            .thenCompose(first -> {
                r.written = first;
                // Water written by a set piece must stay where it was written: read again a few seconds later.
                return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(4, TimeUnit.SECONDS)).thenCompose(ignored -> writtenPieces(r.interior, plan, true));
            })
            .thenCompose(line -> {
                require(line.equals(r.written), "set piece writes", "read twice four seconds apart: first " + r.written + ", then " + line);
                facts.add(line + " (read twice, four seconds apart, the same).");
                // A wing that is no longer complete: one exhibit taken back out of the record.
                return CompletableFuture.runAsync(() -> {
                    TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(r.home, AetherhavenPlugin.get());
                    TownRecord town = tm.getTown(r.townId);
                    TownMuseum.WingState state = town.getMuseum().wing(r.otherWing);
                    r.takenBack = state.donated().keySet().iterator().next();
                    state.donated().remove(r.takenBack);
                    tm.updateTown(town);
                }, r.home);
            })
            .thenCompose(ignored -> refreshAndExpect(r, "with " + r.takenBack + " taken out of the " + r.otherWing + " wing"))
            .thenCompose(line -> {
                facts.add(line);
                return breakOnPurpose(r);
            })
            .thenCompose(broken -> {
                facts.add(broken);
                return refreshAndExpect(r, "after the break and one refresh");
            })
            .thenCompose(line -> {
                facts.add(line);
                try {
                    Files.createDirectories(marker().getParent());
                    Files.writeString(marker(), r.townId.toString());
                } catch (IOException e) {
                    throw new IllegalStateException("marker: " + e);
                }
                facts.add("Town " + r.townId + " saved for the restart check.");
                return CompletableFuture.completedFuture(null);
            });
    }

    /**
     * m2-glue2. Interior thread read of what the real rooms' set pieces wrote, with every exhibit in the record (so
     * every stage of every piece is due): each fluid cell holds its fluid (the Garden Court's basin, the cascade of
     * Rivers and Lakes), and each written block that can be turned stands with its facing turned with its room (the
     * Tank Lamps of the River Pool). Fails when {@code strict} and a fluid cell is dry or a turned block looks wrong.
     */
    static CompletableFuture<String> writtenPieces(World interior, MuseumPlanGenerator.Plan plan, boolean strict) {
        return MuseumInteriorService.checkContext(Universe.get().getDefaultWorld(), interior, MuseumInteriorService.townIdOf(interior)).thenCompose(context ->
            CompletableFuture.supplyAsync(() -> {
                int fluids = 0, wet = 0, turned = 0, turnedRight = 0, blocks = 0, blocksRight = 0;
                List<String> wrong = new ArrayList<>();
                java.util.Set<String> wetPieces = new java.util.TreeSet<>();
                // Pieces whose last stage this record does not reach. With every exhibit given that is a piece asking
                // for more than the catalogue has (the River Pool lamps asked for six river fish; there are four).
                java.util.Set<String> notReached = new java.util.TreeSet<>();
                MuseumFixturePolicy.Facts facts = MuseumFixtures.facts(context.record(), MuseumCatalog.current(), plan);
                for (MuseumFixturePolicy.ReadPiece read : MuseumFixtures.readPieces()) {
                    MuseumSetPiece piece = read.piece();
                    for (MuseumFixtures.Placement place : MuseumFixtures.placements(piece, plan)) {
                        int now = MuseumFixturePolicy.stage(piece.when(), read.stages(), place.roomId(), place.wingId(), facts);
                        int reached = MuseumFixturePolicy.shownStage(piece.sticky(), now, context.record().stage(MuseumFixtures.stageKey(piece, place.roomId())));
                        if (reached < piece.writes().size()) {
                            notReached.add(piece.id() + "@" + place.roomId() + " " + reached + "/" + piece.writes().size());
                        }
                        for (int stage = 0; stage < Math.min(reached, piece.writes().size()); stage++) {
                            for (MuseumSetPiece.Write write : piece.writes().get(stage)) {
                                int[] c = place.cell(write.x(), write.y(), write.z());
                                if (!MuseumFixtures.writes(piece, place, c)) {
                                    continue; // m2-fix-packs: a pack's write outside its room is dropped by the engine too
                                }
                                if (write.fluid() != null) {
                                    fluids++;
                                    int want = com.hypixel.hytale.server.core.asset.type.fluid.Fluid.getAssetMap().getIndex(write.fluid());
                                    if (want > 0 && MuseumFixtures.fluidAt(interior, c[0], c[1], c[2]) == want) {
                                        wet++;
                                        wetPieces.add(piece.id());
                                    } else {
                                        wrong.add(piece.id() + " " + c[0] + "," + c[1] + "," + c[2] + " holds no " + write.fluid());
                                    }
                                    continue;
                                }
                                blocks++;
                                boolean stands = write.block().equals(MuseumFixtures.blockAt(interior, c[0], c[1], c[2]));
                                blocksRight += stands ? 1 : 0;
                                int rotation = MuseumFixtures.writeRotation(write, place.rotation());
                                if (write.facing() != null) {
                                    turned++;
                                    if (stands && MuseumFixtures.stateAt(interior, c[0], c[1], c[2])[0] == rotation) {
                                        turnedRight++;
                                    } else {
                                        wrong.add(piece.id() + " " + write.block() + " at " + c[0] + "," + c[1] + "," + c[2] + " should face " + write.facing()
                                            + " turned with its room (turn " + rotation + "), reads " + MuseumFixtures.blockAt(interior, c[0], c[1], c[2]) + " turn "
                                            + MuseumFixtures.stateAt(interior, c[0], c[1], c[2])[0]);
                                    }
                                }
                            }
                        }
                    }
                }
                // m2-fix-packs 5b: every specimen set piece whose stage is reached stands as ONE still at its turned point.
                int specimens = 0, specimensRight = 0;
                List<String> specimenFacts = new ArrayList<>();
                for (MuseumFixturePolicy.ReadPiece read : MuseumFixtures.readPieces()) {
                    MuseumSetPiece piece = read.piece();
                    if (piece.specimen() == null) {
                        continue;
                    }
                    for (MuseumFixtures.Placement place : MuseumFixtures.placements(piece, plan)) {
                        int now = MuseumFixturePolicy.stage(piece.when(), read.stages(), place.roomId(), place.wingId(), facts);
                        if (MuseumFixturePolicy.shownStage(piece.sticky(), now, context.record().stage(MuseumFixtures.stageKey(piece, place.roomId()))) <= 0) {
                            continue;
                        }
                        double[] p = MuseumFixtures.specimenPoint(piece.specimen(), place);
                        if (!MuseumDisplayService.entitiesAwake(interior, p[0], p[1], p[2])) {
                            specimenFacts.add(piece.id() + " not read: its section's entities are parked");
                            continue;
                        }
                        int near = MuseumFixtures.stillsNear(interior, piece.specimen().model(), p[0], p[1], p[2]);
                        specimens++;
                        specimensRight += near == 1 ? 1 : 0;
                        specimenFacts.add(String.format(java.util.Locale.ROOT, "%s %s at %.2f,%.2f,%.2f: %d standing", piece.id(), piece.specimen().model(), p[0], p[1], p[2], near));
                    }
                }
                if (specimensRight != specimens) {
                    wrong.add("specimen set pieces " + specimenFacts);
                }
                require(!strict || wrong.isEmpty(), "set piece writes", String.valueOf(wrong));
                // m2-fix-packs 5a: each wing room's sign and emblems on the HALL side of its doorway, read back.
                List<MuseumFixtures.HallSign> signs = MuseumFixtures.hallSignsOf(plan);
                List<String> family = MuseumFixtures.hallSignFamily();
                int signsRight = 0, emblemsWanted = 0, emblemsRight = 0;
                java.util.Map<String, String> perArm = new java.util.TreeMap<>();
                List<String> signsWrong = new ArrayList<>();
                for (MuseumFixtures.HallSign sign : signs) {
                    int[] a = sign.anchor();
                    String standing = MuseumFixtures.blockAt(interior, a[0], a[1], a[2]);
                    boolean right = standing != null && family.contains(standing) && MuseumFixtures.stateAt(interior, a[0], a[1], a[2])[0] == sign.rotation();
                    signsRight += right ? 1 : 0;
                    if (!right) {
                        signsWrong.add(sign.roomId() + " " + a[0] + "," + a[1] + "," + a[2] + " reads " + standing);
                    }
                    if (com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getIndex(sign.emblem()) >= 0) {
                        for (int[] e : sign.emblems()) {
                            emblemsWanted++;
                            emblemsRight += sign.emblem().equals(MuseumFixtures.blockAt(interior, e[0], e[1], e[2])) ? 1 : 0;
                        }
                    }
                    MuseumPlanGenerator.Room room = plan.room(sign.roomId());
                    perArm.putIfAbsent(room == null ? "?" : room.arm(), sign.roomId() + " " + standing + " at " + a[0] + "," + a[1] + "," + a[2] + " turn "
                        + MuseumFixtures.stateAt(interior, a[0], a[1], a[2])[0] + " (wanted " + sign.rotation() + "), emblem " + sign.emblem());
                }
                require(!strict || (!signs.isEmpty() && signsRight == signs.size() && emblemsRight == emblemsWanted), "hall signs",
                    signsRight + " of " + signs.size() + " signs, " + emblemsRight + " of " + emblemsWanted + " emblems " + signsWrong);
                return "Set piece writes of the real rooms: " + wet + " of " + fluids + " fluid cells hold their water " + wetPieces + ", " + turnedRight + " of " + turned
                    + " written blocks with a facing stand turned with their room, " + blocksRight + " of " + blocks + " written blocks of the stages reached stand as written (a later stage may overwrite an earlier one); pieces short of their last stage "
                    + notReached + (wrong.isEmpty() ? "" : "; WRONG " + wrong) + ". Hall-side wing signs: " + signsRight + " of " + signs.size()
                    + " doorways carry their room's sign facing the hall, " + emblemsRight + " of " + emblemsWanted + " emblems beside them; first of each arm " + perArm + ". Specimen set pieces: " + specimensRight + " of " + specimens
                    + " stand once at their turned point " + specimenFacts;
            }, interior));
    }

    /** Donates relic {@code index} through the display handler, then reads the dais until it shows the earned stage. */
    private static CompletableFuture<Void> donateRelic(Run r, int index, List<String> facts) {
        if (index >= r.relics.size()) {
            return CompletableFuture.completedFuture(null);
        }
        Relic slot = r.relics.get(index);
        // A display takes its exhibit from the hand only, so the check's donor holds each relic as it uses the plinth.
        r.donor.hold(slot.itemId());
        return CompletableFuture.supplyAsync(() -> MuseumDonations.useDisplay(r.interior, r.donor, slot.x(), slot.y(), slot.z()), r.interior)
            .thenCompose(future -> future)
            .thenCompose(result -> {
                require(result.kind() == MuseumDonations.Kind.DONATED, "donate relic " + (index + 1), result.kind() + " " + result.detail());
                return awaitRight(r, 8000);
            })
            .thenCompose(want -> {
                require(want.shown() == index + 1, "donate relic " + (index + 1), "the record shows " + want.shown());
                if (want.stage() != r.lastStage) {
                    r.raisedByHand.add(want.stage() + " at " + want.shown() + " (dais holds " + MuseumFixturePolicy.fossilBlock(want.stage()) + ")");
                    r.lastStage = want.stage();
                }
                if (index + 1 == r.relics.size() && r.relicsWhole) {
                    require(want.completeWings().contains("relics"), "relics complete", "the record does not see the wing complete");
                    return bannerLine(r, "relics").thenAccept(facts::add);
                }
                return CompletableFuture.completedFuture(null);
            })
            .thenCompose(ignored -> donateRelic(r, index + 1, facts));
    }

    /** Wakes, then polls the real blocks until they match the record (the donation's own pass runs on its own). */
    private static CompletableFuture<MuseumFixtures.Want> awaitRight(Run r, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        return MuseumFixtures.wake(r.interior, r.layout).thenCompose(ignored -> poll(r, deadline));
    }

    private static CompletableFuture<MuseumFixtures.Want> poll(Run r, long deadline) {
        return CompletableFuture.supplyAsync(() -> shownWant(r.home, r.townId), r.home)
            .thenCompose(want -> CompletableFuture.supplyAsync(() -> MuseumFixtures.mismatch(r.interior, r.layout, want), r.interior)
                .thenCompose(wrong -> {
                    if (wrong == null) {
                        return CompletableFuture.completedFuture(want);
                    }
                    require(System.currentTimeMillis() < deadline, "blocks", wrong + " (record: " + want.shown() + " of " + want.total() + " shown, stage " + want.stage() + ")");
                    return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(200, TimeUnit.MILLISECONDS))
                        .thenCompose(again -> poll(r, deadline));
                }));
    }

    private static CompletableFuture<String> expect(Run r, String when) {
        return awaitRight(r, 8000).thenCompose(want -> describe(r, want, when));
    }

    private static CompletableFuture<String> refreshAndExpect(Run r, String when) {
        return refresh(r.home, r.interior, r.townId)
            .thenCompose(ignored -> MuseumFixtures.wake(r.interior, r.layout))
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> shownWant(r.home, r.townId), r.home))
            .thenCompose(want -> CompletableFuture.supplyAsync(() -> {
                String wrong = MuseumFixtures.mismatch(r.interior, r.layout, want);
                require(wrong == null, "blocks " + when, wrong + " (record: " + want.shown() + " of " + want.total() + ", stage " + want.stage() + ")");
                return want;
            }, r.interior))
            .thenCompose(want -> describe(r, want, when));
    }

    /** Interior thread read of the real blocks, as one line. */
    static CompletableFuture<String> describe(Run r, MuseumFixtures.Want want, String when) {
        return describe(r.interior, r.layout, want, when);
    }

    static CompletableFuture<String> describe(World interior, MuseumInteriorLayout layout, MuseumFixtures.Want want, String when) {
        return CompletableFuture.supplyAsync(() -> {
            int[] dais = layout.fossilDais();
            String origin = MuseumFixtures.blockAt(interior, dais[0], dais[1], dais[2]);
            List<MuseumFixturePolicy.Cell> cells = MuseumFixtures.footprint(MuseumFixturePolicy.fossilBlock(want.stage()), 0, dais[0], dais[1], dais[2]);
            MuseumFixturePolicy.Cell far = cells.getLast();
            String farBlock = MuseumFixtures.blockAt(interior, far.x(), far.y(), far.z());
            int[] farState = MuseumFixtures.stateAt(interior, far.x(), far.y(), far.z());
            require(MuseumFixturePolicy.fossilBlock(want.stage()).equals(origin), "dais " + when, "holds " + origin);
            int unfurled = 0;
            List<MuseumFixtures.Banner> banners = MuseumFixtures.banners(layout);
            for (MuseumFixtures.Banner banner : banners) {
                if (MuseumFixturePolicy.BANNER_UNFURLED.equals(MuseumFixtures.blockAt(interior, banner.x(), banner.y(), banner.z()))) {
                    unfurled++;
                }
            }
            require(unfurled == countComplete(layout, want), "banners " + when, unfurled + " banners unfurled in the world");
            return "Read " + when + ": dais " + dais[0] + " " + dais[1] + " " + dais[2] + " holds " + origin + " (record " + want.shown() + " of "
                + want.total() + ", stage " + want.stage() + "), its far filler cell " + far.x() + " " + far.y() + " " + far.z() + " holds "
                + farBlock + " filler " + farState[1] + " (expected " + far.filler() + "), all " + cells.size() + " cells right; "
                + unfurled + " of " + banners.size() + " banners unfurled, complete wings " + new java.util.TreeSet<>(want.completeWings()) + ".";
        }, interior);
    }

    private static int countComplete(MuseumInteriorLayout layout, MuseumFixtures.Want want) {
        int n = 0;
        for (MuseumFixtures.Banner banner : MuseumFixtures.banners(layout)) {
            n += want.completeWings().contains(banner.wingId()) ? 1 : 0;
        }
        return n;
    }

    private static CompletableFuture<String> bannerLine(Run r, String wingId) {
        return CompletableFuture.supplyAsync(() -> {
            List<String> parts = new ArrayList<>();
            for (MuseumFixtures.Banner banner : MuseumFixtures.banners(r.layout)) {
                if (!wingId.equals(banner.wingId())) {
                    continue;
                }
                String low = MuseumFixtures.blockAt(r.interior, banner.x(), banner.y(), banner.z());
                String high = MuseumFixtures.blockAt(r.interior, banner.x(), banner.y() + 1, banner.z());
                int[] state = MuseumFixtures.stateAt(r.interior, banner.x(), banner.y(), banner.z());
                require(MuseumFixturePolicy.BANNER_UNFURLED.equals(low) && MuseumFixturePolicy.BANNER_UNFURLED.equals(high) && state[0] == banner.rotation(),
                    "relics banners", "cell " + banner.x() + " " + banner.y() + " " + banner.z() + " holds " + low + " / " + high + " turn " + state[0]);
                parts.add(banner.x() + " " + banner.y() + " " + banner.z() + " " + low + " turn " + state[0] + ", cell above " + high);
            }
            require(parts.size() >= 2 && parts.size() % 2 == 0, "relics banners", parts.size() + " banners in the relics wing, expected two for each of its rooms");
            return "Relics wing complete through the handler; its banners read: " + String.join("; ", parts) + ".";
        }, r.interior);
    }

    /** Home thread: donations written straight into the record (other wings) until the fossil earns {@code stage}. */
    private static CompletableFuture<Void> recordUpTo(Run r, int stage) {
        return CompletableFuture.runAsync(() -> {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(r.home, plugin);
            TownRecord town = tm.getTown(r.townId);
            TownMuseum museum = town.getMuseum();
            for (MuseumWing wing : MuseumCatalog.current().wings()) {
                for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                    if (MuseumFixtures.want(museum, MuseumCatalog.current()).stage() >= stage) {
                        tm.updateTown(town);
                        return;
                    }
                    MuseumPolicy.record(museum, wing, exhibit.itemId(), "FixtureCheck", r.owner.toString(), 1L);
                }
            }
            tm.updateTown(town);
        }, r.home);
    }

    /** Interior thread: the dais given a wrong stage, one Relics banner removed, one furled banner unfurled. */
    private static CompletableFuture<String> breakOnPurpose(Run r) {
        return CompletableFuture.supplyAsync(() -> {
            int[] dais = r.layout.fossilDais();
            List<String> fossils = new ArrayList<>();
            for (int s = 1; s <= MuseumFixturePolicy.FOSSIL_STAGES; s++) {
                fossils.add(MuseumFixturePolicy.fossilBlock(s));
            }
            MuseumFixtures.place(r.interior, MuseumFixturePolicy.fossilBlock(2), 0, dais[0], dais[1], dais[2], fossils);
            List<String> bannerFamily = List.of(MuseumFixturePolicy.BANNER_FURLED, MuseumFixturePolicy.BANNER_UNFURLED);
            MuseumFixtures.Banner gone = null;
            MuseumFixtures.Banner wrong = null;
            for (MuseumFixtures.Banner banner : MuseumFixtures.banners(r.layout)) {
                if (gone == null && "relics".equals(banner.wingId())) {
                    gone = banner;
                } else if (wrong == null && r.otherWing.equals(banner.wingId())) {
                    wrong = banner;
                }
            }
            require(gone != null && wrong != null, "break", "no banner to break");
            for (MuseumFixturePolicy.Cell cell : MuseumFixtures.footprint(MuseumFixturePolicy.BANNER_UNFURLED, gone.rotation(), gone.x(), gone.y(), gone.z())) {
                ChunkSectionBlockUtil.setBlock(r.interior, cell.x(), cell.y(), cell.z(), BlockType.EMPTY_ID, BlockType.EMPTY, 0, FillerBlockUtil.NO_FILLER, 10);
            }
            MuseumFixtures.place(r.interior, MuseumFixturePolicy.BANNER_UNFURLED, wrong.rotation(), wrong.x(), wrong.y(), wrong.z(), bannerFamily);
            String daisNow = MuseumFixtures.blockAt(r.interior, dais[0], dais[1], dais[2]);
            String goneNow = MuseumFixtures.blockAt(r.interior, gone.x(), gone.y(), gone.z());
            String wrongNow = MuseumFixtures.blockAt(r.interior, wrong.x(), wrong.y(), wrong.z());
            require(MuseumFixturePolicy.fossilBlock(2).equals(daisNow) && goneNow == null && MuseumFixturePolicy.BANNER_UNFURLED.equals(wrongNow),
                "break", "the break did not take: " + daisNow + ", " + goneNow + ", " + wrongNow);
            return "Broken on purpose and read back: dais " + daisNow + ", a Relics banner removed (cell now " + goneNow + "), a "
                + r.otherWing + " banner unfurled though the wing is not complete.";
        }, r.interior);
    }

    private static CompletableFuture<Integer> logCount(Run r, String key) {
        return CompletableFuture.supplyAsync(() -> {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(r.home, AetherhavenPlugin.get()).getTown(r.townId);
            int n = 0;
            for (TownLogEntry entry : town.getTownLog()) {
                n += key.equals(entry.getMessageKey()) ? 1 : 0;
            }
            return n;
        }, r.home);
    }

    /** After a restart: read the kept fixtures before anything refreshes them. */
    static final class After extends AbstractAsyncCommand {
        After() {
            super("museumfixturesafter", "Walk-in Museum: after a restart, read the kept fossil and banners without refreshing");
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
            World home = Universe.get().getDefaultWorld();
            UUID townId;
            try {
                townId = UUID.fromString(Files.readString(marker()).trim());
            } catch (IOException | RuntimeException e) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no fixture marker from museumfixtures (" + e + ")"));
            }
            if (home == null) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no default world"));
            }
            MuseumInteriorLayout layout = MuseumInteriorLayout.current();
            String name = MuseumInteriorService.worldName(townId);
            return CompletableFuture.supplyAsync(() -> shownWant(home, townId), home).thenCompose(want -> {
                require(want.shown() > 0, "town", "the saved record of " + townId + " shows nothing");
                World already = Universe.get().getWorld(name);
                CompletableFuture<World> world = already != null ? CompletableFuture.completedFuture(already)
                    : CompletableFuture.supplyAsync(() -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)), home)
                        .thenCompose(open -> open);
                return world.thenCompose(interior -> MuseumFixtures.wake(interior, layout)
                    .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                        String wrong = MuseumFixtures.mismatch(interior, layout, want);
                        require(wrong == null, "blocks after the restart", wrong);
                        return want;
                    }, interior))
                    .thenCompose(w -> describe(interior, layout, w, "after the restart, before any refresh by this check"))
                    .thenCompose(line -> writtenPieces(interior, layout.plan(), true).thenApply(written -> line + " " + written + ".")));
            });
        }
    }

    /**
     * {@code /ah test museumsetpieces}: the set piece engine on real blocks. Console only, test servers only. Makes a
     * town, opens its interior (the rotunda's dais is the first museum's), then places two stub probe rooms in the void
     * beside the galleries, one as built and one at a quarter turn, in a plan made here (the real plan is m2-plan's and
     * still empty in this checkout). Runs {@link MuseumFixtures#settle} on the home thread and the registered step
     * through {@link MuseumShows#reconcile} on the interior's thread, exactly as the open and the placing will, and reads
     * the blocks back: every condition kind, sticky replay after the record dropped and the cells were reset as a
     * rebuild resets them, the fossil high-water of an old save with no letter, a set paid once.
     */
    static final class SetPieces extends AbstractAsyncCommand {
        static final String SP_PREFIX = "Museum set pieces check: ";
        private static final String STONE = "Rock_Stone";
        private static final String SIGN = "Aetherhaven_Museum_Wing_Sign";
        private static final String SIGN_HALF = "Aetherhaven_Museum_Wing_Sign_Half";
        private static final String SIGN_FULL = "Aetherhaven_Museum_Wing_Sign_Full";
        private static final String PLAQUE = "Aetherhaven_Museum_Set_Plaque";
        private static final String PLAQUE_SEALED = "Aetherhaven_Museum_Set_Plaque_Sealed";

        SetPieces() {
            super("museumsetpieces", "Walk-in Museum: every set piece condition, sticky replay and turned rooms, read from the real blocks");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            if (ctx.isPlayer()) {
                report.accept(SP_PREFIX + "run it from the server console; it makes its own town.");
                return CompletableFuture.completedFuture(null);
            }
            List<String> facts = new ArrayList<>();
            List<MuseumFixturePolicy.ReadPiece> before = MuseumFixtures.readPieces();
            return go(facts).orTimeout(180, TimeUnit.SECONDS).handle((done, error) -> {
                MuseumFixtures.swapPiecesForCheck(before);
                report.accept(error == null
                    ? SP_PREFIX + "PASS. " + String.join(" ", facts)
                    : SP_PREFIX + "FAIL at " + root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }

        private static final class S {
            World home;
            World interior;
            UUID townId;
            UUID owner;
            MuseumPlanGenerator.Plan plan;
            List<String> relics = new ArrayList<>();
            String setWing;
            String setId;
            final List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
            final List<String> oldSaveEvents = new java.util.concurrent.CopyOnWriteArrayList<>();
            UUID oldSaveTown = UUID.randomUUID();
            int[] dais;
        }

        private static MuseumPlanGenerator.Room room(String id, int ox, int oy, int oz, int rotation) {
            int[] a = MuseumPlanGenerator.turnCell(rotation, 0, 0);
            int[] b = MuseumPlanGenerator.turnCell(rotation, 12, 14);
            int[] box = {ox + Math.min(a[0], b[0]), oy, oz + Math.min(a[1], b[1]), ox + Math.max(a[0], b[0]), oy + 7, oz + Math.max(a[1], b[1])};
            return new MuseumPlanGenerator.Room(id, "relics", "aetherhaven_museum.wing.relics.name", null, 900, "arms",
                "stub", 1, rotation == 0, rotation, ox, oy, oz, box, null, List.of());
        }

        private static MuseumSetPiece writes(String id, String room, String wing, MuseumSetPiece.When when, int[][] cells) {
            List<List<MuseumSetPiece.Write>> stages = new ArrayList<>();
            for (int[] c : cells) {
                stages.add(List.of(new MuseumSetPiece.Write(c[0], c[1], c[2], STONE)));
            }
            return new MuseumSetPiece(1, id, room, wing, true, when, null, null, List.of(), stages, null);
        }

        private static MuseumFixturePolicy.ReadPiece read(MuseumSetPiece piece) {
            return new MuseumFixturePolicy.ReadPiece(piece, null, "check");
        }

        private static CompletableFuture<Void> go(List<String> facts) {
            S s = new S();
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            s.home = Universe.get().getDefaultWorld();
            if (plugin == null || s.home == null) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
            }
            s.townId = UUID.randomUUID();
            s.owner = UUID.randomUUID();
            com.hexvane.aetherhaven.plugin.CuriosityEvents.subscribe(com.hexvane.aetherhaven.plugin.CuriosityEvents.MUSEUM_COUNT_STEP, e -> {
                if (s.townId.equals(e.townId())) {
                    s.events.add(e.get("setPiece") + "=" + e.get("stage"));
                }
                if (s.oldSaveTown.equals(e.townId())) {
                    s.oldSaveEvents.add(e.get("setPiece") + "=" + e.get("stage"));
                }
            });
            return CompletableFuture.supplyAsync(() -> {
                require(MuseumService.available(), "setup", "the Museum pack is not loaded");
                List<String> ids = new ArrayList<>();
                for (MuseumFixturePolicy.ReadPiece piece : MuseumFixtures.readPieces()) {
                    ids.add(piece.piece().id());
                }
                for (String core : List.of("core_fossil", "core_banners", "core_signs", "core_count")) {
                    require(ids.contains(core), "reload", core + " was not read; read " + ids);
                }
                facts.add("Read " + ids.size() + " set pieces from the jar and packs: " + ids + ".");
                for (String block : List.of(STONE, SIGN, SIGN_HALF, SIGN_FULL, PLAQUE, PLAQUE_SEALED, MuseumFixturePolicy.BANNER_FURLED, MuseumFixturePolicy.BANNER_UNFURLED)) {
                    require(BlockType.getAssetMap().getIndex(block) >= 0, "assets", block + " is not in this game");
                }
                MuseumCatalog catalog = MuseumCatalog.current();
                MuseumWing relics = catalog.wing("relics");
                require(relics != null && relics.exhibits().size() >= 8, "catalog", "the relics wing is too small");
                for (MuseumWing.Exhibit exhibit : relics.exhibits()) {
                    s.relics.add(exhibit.itemId());
                }
                for (MuseumWing wing : catalog.wings()) {
                    for (MuseumWing.ExhibitSet set : wing.sets()) {
                        if (s.setWing == null && !wing.exhibitsOf(set.id()).isEmpty()) {
                            s.setWing = wing.id();
                            s.setId = set.id();
                        }
                    }
                }
                require(s.setWing != null, "catalog", "no wing has a set");
                TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(s.home, plugin);
                TownRecord town = new TownRecord(s.townId, s.owner, s.home.getName(), 4352, 128, 4352, 1, 1, System.currentTimeMillis());
                town.setDisplayName("Museum Set Pieces Fixture");
                tm.putTown(town);
                return town;
            }, s.home)
                .thenCompose(town -> MuseumInteriorService.open(s.home, s.townId, new Transform(0.5, 130.0, 0.5)))
                .thenCompose(interior -> {
                    s.interior = interior;
                    MuseumInteriorLayout layout = MuseumInteriorLayout.current();
                    s.dais = layout.fossilDais();
                    require(s.dais != null, "layout", "no fossil dais");
                    MuseumInteriorLayout.Module rotunda = null;
                    for (MuseumInteriorLayout.Module module : layout.modules()) {
                        if ("rotunda".equals(module.id())) {
                            rotunda = module;
                        }
                    }
                    require(rotunda != null, "layout", "no rotunda module");
                    // m2-hall7: the cell comes from core_fossil itself (it moved with the new central hall), not a number here.
                    int[] fossilCell = null;
                    for (MuseumFixturePolicy.ReadPiece read : MuseumFixtures.readPieces()) {
                        if ("core_fossil".equals(read.piece().id())) {
                            fossilCell = read.piece().cell();
                        }
                    }
                    require(fossilCell != null, "layout", "no core_fossil set piece with a cell");
                    require(rotunda.x() + fossilCell[0] == s.dais[0] && rotunda.y() + fossilCell[1] == s.dais[1] && rotunda.z() + fossilCell[2] == s.dais[2], "layout",
                        "core_fossil's cell " + fossilCell[0] + " " + fossilCell[1] + " " + fossilCell[2] + " of the rotunda is not the dais");
                    int ox = rotunda.x() - 60;
                    int oy = rotunda.y();
                    int oz = rotunda.z();
                    MuseumPlanGenerator.Room a = room("probe_a", ox, oy, oz, 0);
                    MuseumPlanGenerator.Room b = room("probe_b", ox, oy, oz + 40, 1);
                    List<MuseumSeat> mountSeats = new ArrayList<>();
                    for (int i = 0; i < 2; i++) {
                        mountSeats.add(new MuseumSeat("probe_a", "probe_mount", null, i, "relics", s.relics.get(i), List.of(), null, "item", ox + 1.5, oy + 1, oz + 1.5, 0f, 0));
                    }
                    MuseumMount mount = new MuseumMount("probe_a", "probe_mount", "relics", ox + 1, oy + 1, oz + 1, "packing_crate", "south",
                        List.of(), List.of(), 0, null, null, mountSeats);
                    List<MuseumSeat> residents = new ArrayList<>();
                    for (int i = 2; i < 4; i++) {
                        residents.add(new MuseumSeat("probe_a", null, "probe_pool", i, "relics", s.relics.get(i), List.of(), null, "habitat", ox + 3.5, oy + 1, oz + 3.5, 0f, 0));
                    }
                    MuseumHabitat pool = new MuseumHabitat("probe_a", "probe_pool", "relics", "pond", "swim", 4, List.of(), 0, null, null, java.util.Map.of(), residents);
                    s.plan = new MuseumPlanGenerator.Plan(List.of(a, b), List.of(mount), List.of(pool), List.of(), List.of(), List.of(), "check");
                    List<MuseumFixturePolicy.ReadPiece> pieces = new ArrayList<>(MuseumFixtures.readPieces());
                    for (String roomId : List.of("probe_a", "probe_b")) {
                        pieces.add(read(writes("probe_fraction_" + roomId, roomId, null,
                            new MuseumSetPiece.When(null, new double[] {0.15, 0.3}, null, null, null, null, null), new int[][] {{2, 1, 3}, {4, 1, 3}})));
                    }
                    pieces.add(read(writes("probe_mount", "probe_a", null,
                        new MuseumSetPiece.When(null, null, null, null, "probe_mount", null, null), new int[][] {{6, 1, 6}})));
                    pieces.add(read(writes("probe_pool", "probe_a", null,
                        new MuseumSetPiece.When(null, null, null, null, null, java.util.Map.of("probe_pool", new int[] {1, 2}), null), new int[][] {{7, 1, 6}, {8, 1, 6}})));
                    pieces.add(read(writes("probe_allof", "probe_a", null,
                        new MuseumSetPiece.When(null, null, null, null, null, null, List.of(s.relics.get(4), s.relics.get(5))), new int[][] {{9, 1, 6}})));
                    pieces.add(read(writes("probe_set", "probe_a", s.setWing,
                        new MuseumSetPiece.When(null, null, null, s.setId, null, null, null), new int[][] {{10, 1, 6}})));
                    pieces.add(read(writes("probe_museum", "probe_b", null,
                        new MuseumSetPiece.When(new double[] {0.01}, null, null, null, null, null, null), new int[][] {{6, 1, 6}})));
                    for (String roomId : List.of("probe_a", "probe_b")) {
                        // A fixed cell with a base: the Set Plaque the prefab holds is sealed when the set is whole.
                        pieces.add(new MuseumFixturePolicy.ReadPiece(new MuseumSetPiece(1, "probe_plaque_" + roomId, roomId, s.setWing, true,
                            new MuseumSetPiece.When(null, null, null, s.setId, null, null, null), new int[] {11, 2, 1}, null,
                            List.of(PLAQUE_SEALED), List.of(), null), PLAQUE, "check"));
                    }
                    MuseumFixtures.swapPiecesForCheck(pieces);
                    List<int[]> cells = new ArrayList<>();
                    for (MuseumPlanGenerator.Room room : s.plan.rooms()) {
                        int[] box = room.box();
                        cells.addAll(MuseumDisplayService.sectionCells(box[0] - 1, box[1] - 1, box[2] - 1, box[3] + 1, box[4] + 1, box[5] + 1));
                    }
                    cells.addAll(MuseumDisplayService.sectionCells(s.dais[0] - 2, s.dais[1] - 1, s.dais[2] - 2, s.dais[0] + 3, s.dais[1] + 4, s.dais[2] + 3));
                    return MuseumDisplayService.wake(interior, cells);
                })
                // The stub rooms "as pasted": a furled banner and a plain sign in each, the turned one at a quarter turn.
                .thenCompose(ignored -> CompletableFuture.runAsync(() -> resetStub(s, true), s.interior))
                .thenCompose(ignored -> settleAndStep(s, null, null))
                .thenCompose(settled -> CompletableFuture.supplyAsync(() -> {
                    require(MuseumFixturePolicy.fossilBlock(1).equals(MuseumFixtures.blockAt(s.interior, s.dais[0], s.dais[1], s.dais[2])), "empty record",
                        "the dais holds " + MuseumFixtures.blockAt(s.interior, s.dais[0], s.dais[1], s.dais[2]));
                    for (String room : List.of("probe_a", "probe_b")) {
                        require(stands(s, room, MuseumFixturePolicy.BANNER_FURLED, 6, 1, 1), "empty record", room + " banner is not furled: " + at(s, room, 6, 1, 1));
                        require(stands(s, room, SIGN, 3, 4, 1), "empty record", room + " sign is not plain: " + at(s, room, 3, 4, 1));
                        require(at(s, room, 2, 1, 3) == null, "empty record", room + " fraction cell already holds " + at(s, room, 2, 1, 3));
                        require(stands(s, room, PLAQUE, 11, 2, 1), "empty record", room + " plaque reads " + at(s, room, 11, 2, 1));
                    }
                    return "Empty record: dais " + MuseumFixtures.blockAt(s.interior, s.dais[0], s.dais[1], s.dais[2])
                        + ", both stub banners furled, signs plain and plaques unsealed, no probe written; settle raised " + settled.raised() + ".";
                }, s.interior))
                .thenCompose(line -> {
                    facts.add(line);
                    // Relics 0 to 5 (half the wing: both fraction stages, the mount, both residents, allOf), every
                    // exhibit of one set, and enough of the rest for the fossil's second stage.
                    return CompletableFuture.supplyAsync(() -> {
                        TownMuseum live = town(s).getMuseum();
                        for (int i = 0; i < 6; i++) {
                            give(live, "relics", s.relics.get(i));
                        }
                        MuseumWing setWing = MuseumCatalog.current().wing(s.setWing);
                        for (MuseumWing.Exhibit exhibit : setWing.exhibitsOf(s.setId)) {
                            give(live, s.setWing, exhibit.itemId());
                        }
                        int total = MuseumCatalog.current().totalExhibits();
                        int need = (int) Math.ceil(total * 0.08);
                        for (MuseumWing wing : MuseumCatalog.current().wings()) {
                            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                                if (MuseumPolicy.donatedTotal(live, MuseumCatalog.current().wings()) >= need) {
                                    break;
                                }
                                if (!"relics".equals(wing.id())) {
                                    give(live, wing.id(), exhibit.itemId());
                                }
                            }
                        }
                        return null;
                    }, s.home);
                })
                .thenCompose(ignored -> settleAndStep(s, s.owner, s.plan.mounts().get(0).seats().get(0)))
                .thenCompose(settled -> CompletableFuture.supplyAsync(() -> {
                    require(settled.setsCompleted().contains(s.setWing + ":" + s.setId), "set", "the set was not marked paid: " + settled.setsCompleted());
                    require(MuseumFixturePolicy.fossilBlock(2).equals(MuseumFixtures.blockAt(s.interior, s.dais[0], s.dais[1], s.dais[2])), "fossil",
                        "the dais holds " + MuseumFixtures.blockAt(s.interior, s.dais[0], s.dais[1], s.dais[2]));
                    for (String room : List.of("probe_a", "probe_b")) {
                        require(STONE.equals(at(s, room, 2, 1, 3)) && STONE.equals(at(s, room, 4, 1, 3)), "wingFraction", room + " reads " + at(s, room, 2, 1, 3) + " / " + at(s, room, 4, 1, 3));
                        require(stands(s, room, SIGN_HALF, 3, 4, 1), "signs", room + " sign reads " + at(s, room, 3, 4, 1));
                        require(stands(s, room, PLAQUE_SEALED, 11, 2, 1), "plaque", room + " plaque reads " + at(s, room, 11, 2, 1) + " turn " + turnOf(s, room, 11, 2, 1));
                    }
                    for (int[] c : new int[][] {{6, 1, 6}, {7, 1, 6}, {8, 1, 6}, {9, 1, 6}, {10, 1, 6}}) {
                        require(STONE.equals(at(s, "probe_a", c[0], c[1], c[2])), "conditions", "probe_a " + c[0] + " " + c[1] + " " + c[2] + " reads " + at(s, "probe_a", c[0], c[1], c[2]));
                    }
                    require(STONE.equals(at(s, "probe_b", 6, 1, 6)), "museumFraction", "probe_b reads " + at(s, "probe_b", 6, 1, 6));
                    int[] turned = s.plan.toWorld("probe_b", 4, 1, 3);
                    return "Half the relics, one set, " + MuseumFixtures.facts(town(s).peekMuseum(), MuseumCatalog.current(), s.plan).museumShown()
                        + " pieces: dais " + MuseumFixtures.blockAt(s.interior, s.dais[0], s.dais[1], s.dais[2]) + "; wingFraction stage 2 in both rooms (turned room's second cell at "
                        + turned[0] + " " + turned[1] + " " + turned[2] + " holds " + MuseumFixtures.blockAt(s.interior, turned[0], turned[1], turned[2])
                        + "); mountComplete, habitatCount 2, allOf, setComplete, museumFraction cells hold " + STONE
                        + "; both signs " + SIGN_HALF + " (turn " + turnOf(s, "probe_b", 3, 4, 1) + " in the turned room); both Set Plaques swapped in place to " + PLAQUE_SEALED + " (turn " + turnOf(s, "probe_a", 11, 2, 1) + " and " + turnOf(s, "probe_b", 11, 2, 1) + "); set paid " + settled.setsCompleted()
                        + "; letters posted " + s.events + ".";
                }, s.interior))
                .thenCompose(line -> {
                    facts.add(line);
                    return CompletableFuture.supplyAsync(() -> {
                        require(s.events.stream().filter(e -> e.equals("core_fossil=2")).count() == 1, "events", "core_fossil=2 posted " + s.events);
                        TownMuseum live = town(s).getMuseum();
                        for (String relic : s.relics) {
                            give(live, "relics", relic);
                        }
                        live.wing("relics").markCompleted();
                        return null;
                    }, s.home);
                })
                .thenCompose(ignored -> settleAndStep(s, s.owner, null))
                .thenCompose(settled -> CompletableFuture.supplyAsync(() -> {
                    require(!settled.setsCompleted().contains(s.setWing + ":" + s.setId), "set", "a set was paid twice: " + settled.setsCompleted());
                    for (String room : List.of("probe_a", "probe_b")) {
                        require(stands(s, room, MuseumFixturePolicy.BANNER_UNFURLED, 6, 1, 1), "wingComplete", room + " banner reads " + at(s, room, 6, 1, 1));
                        require(stands(s, room, SIGN_FULL, 3, 4, 1), "signs", room + " sign reads " + at(s, room, 3, 4, 1));
                    }
                    return "Relics complete: both banners " + MuseumFixturePolicy.BANNER_UNFURLED + " with every cell's turn and filler right (turned room turn "
                        + turnOf(s, "probe_b", 6, 1, 1) + "), both signs " + SIGN_FULL + ", the set not paid again.";
                }, s.interior))
                .thenCompose(line -> {
                    facts.add(line);
                    // Every donation taken out of the record, then the cells put back as a rebuild's paste leaves them.
                    return CompletableFuture.supplyAsync(() -> {
                        for (TownMuseum.WingState wing : town(s).getMuseum().wings().values()) {
                            wing.donated().clear();
                        }
                        return null;
                    }, s.home);
                })
                .thenCompose(ignored -> CompletableFuture.runAsync(() -> resetStub(s, false), s.interior))
                .thenCompose(ignored -> settleAndStep(s, s.owner, null))
                .thenCompose(settled -> CompletableFuture.supplyAsync(() -> {
                    require(settled.raised().isEmpty(), "sticky", "a stage moved with an empty record: " + settled.raised());
                    require(MuseumFixturePolicy.fossilBlock(2).equals(MuseumFixtures.blockAt(s.interior, s.dais[0], s.dais[1], s.dais[2])), "replay",
                        "the dais holds " + MuseumFixtures.blockAt(s.interior, s.dais[0], s.dais[1], s.dais[2]));
                    for (String room : List.of("probe_a", "probe_b")) {
                        require(STONE.equals(at(s, room, 2, 1, 3)) && STONE.equals(at(s, room, 4, 1, 3)), "replay", room + " fraction reads " + at(s, room, 2, 1, 3) + " / " + at(s, room, 4, 1, 3));
                        require(stands(s, room, SIGN_FULL, 3, 4, 1), "replay", room + " sign reads " + at(s, room, 3, 4, 1));
                        require(stands(s, room, MuseumFixturePolicy.BANNER_UNFURLED, 6, 1, 1), "replay", room + " banner reads " + at(s, room, 6, 1, 1));
                        require(stands(s, room, PLAQUE_SEALED, 11, 2, 1), "replay", room + " plaque reads " + at(s, room, 11, 2, 1));
                    }
                    return "Record emptied and every cell reset as a rebuild pastes it: settle raised nothing, the step put back dais "
                        + MuseumFixtures.blockAt(s.interior, s.dais[0], s.dais[1], s.dais[2]) + ", both fraction stages, both full signs, both sealed plaques and both banners (completed flag) in the unturned and the turned room.";
                }, s.interior))
                .thenCompose(line -> {
                    facts.add(line);
                    return CompletableFuture.supplyAsync(() -> {
                        // An old save: pieces given before Museum 2, no stages stored. The first settle sets the
                        // fossil's high-water against the first museum's 124 and posts no letter; a second changes nothing.
                        List<String> parts = new ArrayList<>();
                        for (int[] want : new int[][] {{81, 4}, {124, 5}}) {
                            TownMuseum old = new TownMuseum();
                            int given = 0;
                            for (MuseumWing wing : MuseumCatalog.current().wings()) {
                                for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                                    if (given < want[0]) {
                                        give(old, wing.id(), exhibit.itemId());
                                        given++;
                                    }
                                }
                            }
                            MuseumFixtures.Settled first = MuseumFixtures.settle(s.oldSaveTown, old, MuseumPlanGenerator.Plan.EMPTY, null);
                            MuseumFixtures.Settled second = MuseumFixtures.settle(s.oldSaveTown, old, MuseumPlanGenerator.Plan.EMPTY, null);
                            require(old.stage("core_fossil") == want[1], "old save", "fossil high-water " + old.stage("core_fossil") + " for " + given + " pieces, expected " + want[1]);
                            require(second.raised().isEmpty() && second.setsCompleted().isEmpty(), "old save", "the second settle changed " + second);
                            parts.add(given + " pieces: first settle " + first.raised() + ", second settle changed nothing");
                        }
                        require(s.oldSaveEvents.isEmpty(), "old save", "letters posted " + s.oldSaveEvents);
                        return "Old saves with no stages (catalogue now " + MuseumCatalog.current().totalExhibits() + "): " + String.join("; ", parts) + "; no letter.";
                    }, s.home);
                })
                .thenAccept(facts::add);
        }

        private static TownRecord town(S s) {
            return AetherhavenWorldRegistries.getOrCreateTownManager(s.home, AetherhavenPlugin.get()).getTown(s.townId);
        }

        private static void give(TownMuseum museum, String wingId, String itemId) {
            museum.wing(wingId).donated().putIfAbsent(itemId, new TownMuseum.Donation("SetPieceCheck", null, 1L, null));
        }

        /** Home: settle on the live record, snapshot; interior: the reconcile, which runs the registered step. */
        private static CompletableFuture<MuseumFixtures.Settled> settleAndStep(S s, UUID donor, MuseumSeat placed) {
            return CompletableFuture.supplyAsync(() -> {
                TownMuseum live = town(s).getMuseum();
                MuseumFixtures.Settled settled = MuseumFixtures.settle(s.townId, live, s.plan, donor);
                return new Object[] {settled, live.snapshot()};
            }, s.home).thenCompose(pair -> CompletableFuture.supplyAsync(() -> {
                MuseumShows.reconcile(new com.hexvane.aetherhaven.museum.show.MuseumShow.Context(s.townId, s.interior, s.plan, (TownMuseum) pair[1], List.of(), placed));
                return (MuseumFixtures.Settled) pair[0];
            }, s.interior));
        }

        /** Interior: the stub rooms as their paste leaves them (banner furled, sign plain, probe cells air, fossil 1). */
        private static void resetStub(S s, boolean first) {
            List<String> banners = List.of(MuseumFixturePolicy.BANNER_FURLED, MuseumFixturePolicy.BANNER_UNFURLED);
            List<String> signs = List.of(SIGN, SIGN_HALF, SIGN_FULL);
            for (MuseumPlanGenerator.Room room : s.plan.rooms()) {
                int turn = room.rotation();
                int[] b = s.plan.toWorld(room.id(), 6, 1, 1);
                MuseumFixtures.place(s.interior, MuseumFixturePolicy.BANNER_FURLED, turn, b[0], b[1], b[2], banners);
                int[] g = s.plan.toWorld(room.id(), 3, 4, 1);
                MuseumFixtures.place(s.interior, SIGN, turn, g[0], g[1], g[2], signs);
                int[] p = s.plan.toWorld(room.id(), 11, 2, 1);
                MuseumFixtures.place(s.interior, PLAQUE, turn, p[0], p[1], p[2], List.of(PLAQUE, PLAQUE_SEALED));
                for (int[] c : new int[][] {{2, 1, 3}, {4, 1, 3}, {6, 1, 6}, {7, 1, 6}, {8, 1, 6}, {9, 1, 6}, {10, 1, 6}}) {
                    int[] w = s.plan.toWorld(room.id(), c[0], c[1], c[2]);
                    ChunkSectionBlockUtil.setBlock(s.interior, w[0], w[1], w[2], BlockType.EMPTY_ID, BlockType.EMPTY, 0, FillerBlockUtil.NO_FILLER, 0);
                }
            }
            List<String> fossils = new ArrayList<>();
            for (int stage = 1; stage <= MuseumFixturePolicy.FOSSIL_STAGES; stage++) {
                fossils.add(MuseumFixturePolicy.fossilBlock(stage));
            }
            MuseumFixtures.place(s.interior, MuseumFixturePolicy.fossilBlock(1), 0, s.dais[0], s.dais[1], s.dais[2], fossils);
        }

        private static String at(S s, String room, int x, int y, int z) {
            int[] w = s.plan.toWorld(room, x, y, z);
            return MuseumFixtures.blockAt(s.interior, w[0], w[1], w[2]);
        }

        private static int turnOf(S s, String room, int x, int y, int z) {
            int[] w = s.plan.toWorld(room, x, y, z);
            return MuseumFixtures.stateAt(s.interior, w[0], w[1], w[2])[0];
        }

        /** Every cell of the block stands right (id, the room's turn, filler) at the room cell. */
        private static boolean stands(S s, String room, String block, int x, int y, int z) {
            int[] w = s.plan.toWorld(room, x, y, z);
            int turn = s.plan.room(room).rotation();
            List<MuseumFixturePolicy.Cell> cells = MuseumFixtures.footprint(block, turn, w[0], w[1], w[2]);
            for (MuseumFixturePolicy.Cell cell : cells) {
                int[] state = MuseumFixtures.stateAt(s.interior, cell.x(), cell.y(), cell.z());
                if (!block.equals(MuseumFixtures.blockAt(s.interior, cell.x(), cell.y(), cell.z())) || state[0] != turn || state[1] != cell.filler()) {
                    return false;
                }
            }
            return !cells.isEmpty();
        }
    }
}
