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
        return text -> {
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

    /** State shared along the chain. */
    private static final class Run {
        World home;
        World interior;
        UUID townId;
        UUID owner;
        MuseumInteriorLayout layout;
        List<MuseumInteriorLayout.Slot> relics;
        MuseumDonations.PackDonor donor;
        int total;
        int lastStage = 1;
        final List<String> raisedByHand = new ArrayList<>();
        String otherWing;
        String takenBack;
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
        for (MuseumInteriorLayout.Slot slot : r.layout.slots()) {
            if ("relics".equals(slot.wingId())) {
                r.relics.add(slot);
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
            require(relics != null && r.relics.size() == relics.exhibits().size(), "layout", "the relics wing has " + r.relics.size() + " slots");
            r.total = catalog.totalExhibits();
            for (MuseumWing wing : catalog.wings()) {
                if (!"relics".equals(wing.id()) && !wing.exhibits().isEmpty() && r.otherWing == null) {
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
                java.util.Map<String, Integer> perWing = new java.util.TreeMap<>();
                for (MuseumInteriorLayout.Module module : r.layout.modules()) {
                    if (module.wingId() != null) {
                        perWing.put(module.wingId(), 0);
                    }
                }
                for (MuseumFixtures.Banner banner : MuseumFixtures.banners(r.layout)) {
                    perWing.merge(banner.wingId(), 1, Integer::sum);
                }
                require(!perWing.isEmpty() && perWing.values().stream().allMatch(n -> n == 2), "layout",
                    "every wing room should have two banners by its doorway; found " + perWing);
                return expect(r, "on the first visit");
            })
            .thenCompose(line -> {
                facts.add(line);
                for (MuseumInteriorLayout.Slot slot : r.relics) {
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

    /** Donates relic {@code index} through the display handler, then reads the dais until it shows the earned stage. */
    private static CompletableFuture<Void> donateRelic(Run r, int index, List<String> facts) {
        if (index >= r.relics.size()) {
            return CompletableFuture.completedFuture(null);
        }
        MuseumInteriorLayout.Slot slot = r.relics.get(index);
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
                if (index + 1 == r.relics.size()) {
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
        return CompletableFuture.supplyAsync(() -> MuseumFixtures.want(r.home, r.townId), r.home)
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
        return MuseumFixtures.refresh(r.home, r.interior, r.townId)
            .thenCompose(ignored -> MuseumFixtures.wake(r.interior, r.layout))
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> MuseumFixtures.want(r.home, r.townId), r.home))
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
            require(parts.size() == 2, "relics banners", parts.size() + " banners in the relics wing, expected 2");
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
            return CompletableFuture.supplyAsync(() -> MuseumFixtures.want(home, townId), home).thenCompose(want -> {
                require(want.shown() > 0, "town", "the saved record of " + townId + " shows nothing");
                World already = Universe.get().getWorld(name);
                require(already != null || Universe.get().isWorldLoadable(name), "interior", "no world " + name);
                CompletableFuture<World> world = already != null ? CompletableFuture.completedFuture(already) : Universe.get().loadWorld(name);
                return world.thenCompose(interior -> MuseumFixtures.wake(interior, layout)
                    .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                        String wrong = MuseumFixtures.mismatch(interior, layout, want);
                        require(wrong == null, "blocks after the restart", wrong);
                        return want;
                    }, interior))
                    .thenCompose(w -> describe(interior, layout, w, "after the restart, before any refresh by this check")));
            });
        }
    }
}
