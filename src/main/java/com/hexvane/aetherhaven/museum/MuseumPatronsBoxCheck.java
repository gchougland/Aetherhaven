package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.annotation.Nonnull;

/**
 * {@code /ah test museumbox} and {@code museumboxafter} (m2-box6): the Patrons' Box on a real interior of the real plan.
 * Console. The first proves, in order: the daily rate grows with the collection and follows the data file; the box fills
 * by day and stops at its cap, and a clock that went back pays nothing; the box block shows the state its amount asks
 * for; a stranger is refused with a line and nothing moves; a member collects every coin; two members at once take the
 * coins once between them; a full pack leaves the coins owed in the record. Every collection keeps the sum of pack, owed
 * and box equal to what the box held. It leaves the town for the twin, which reads the coins, the owed stack and the box
 * block back after a restart, before anything refreshes them. Player commands for the kill test: {@code museumboxfill},
 * {@code museumboxcollect} (the box block's own handler) and {@code museumboxread}.
 */
final class MuseumPatronsBoxCheck extends AbstractAsyncCommand {
    static final String PREFIX = "Museum box check: ";
    static final String AFTER = "Museum box restart check: ";
    static final String READ = "Museum box read: ";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String COIN = GoldCoinPayment.coinItemId();
    /** What fills the one slot of the full pack in step 7. */
    private static final String FILLER = "Deco_Starfish";

    private MuseumPatronsBoxCheck() {
        super("museumbox", "Museum Patrons' Box: accrual, cap, the box block, collecting, strangers, two at once, a full pack");
        setPermissionGroups("hytale:WorldEditor");
    }

    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumPatronsBoxCheck());
        AetherhavenTestCommand.addFeatureCheck(new After());
        AetherhavenTestCommand.addFeatureCheck(new Fill());
        AetherhavenTestCommand.addFeatureCheck(new Collect());
        AetherhavenTestCommand.addFeatureCheck(new ReadState());
    }

    private static Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-box-fixture.txt");
    }

    private static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }

    private static Consumer<String> reporter(CommandContext ctx) {
        return said -> {
            String text = MuseumInteriorService.checkLine(said);
            ctx.sendMessage(Message.raw(text));
            LOG.atInfo().log(text);
        };
    }

    private static String rootMessage(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getMessage();
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        Consumer<String> report = reporter(ctx);
        List<String> facts = new ArrayList<>();
        return run(facts).orTimeout(120, TimeUnit.SECONDS).handle((done, error) -> {
            report.accept(error == null ? PREFIX + "PASS. " + String.join(" ", facts)
                : PREFIX + "FAIL at " + rootMessage(error) + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
            return null;
        });
    }

    /** A museum record of the first {@code pieces} seats of the plan (in memory only), for the rate by size. */
    private static TownMuseum museumOf(int pieces) {
        TownMuseum museum = new TownMuseum();
        MuseumCatalog catalog = MuseumCatalog.current();
        int written = 0;
        for (MuseumWing wing : catalog.wings()) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                if (written >= pieces) {
                    break;
                }
                if (MuseumPolicy.record(museum, wing, exhibit.itemId(), "BoxCheck", null, 0L, null)) {
                    written++;
                }
            }
            if (MuseumPolicy.complete(museum, wing)) {
                museum.wing(wing.id()).markCompleted();
            }
        }
        return museum;
    }

    private static int expectedDaily(MuseumPatronsBoxTuning t, int shown, int total, int wings) {
        if (shown <= 0) {
            return 0;
        }
        int steps = 0;
        for (double s : t.countSteps()) {
            steps += shown >= Math.ceil(s * total - 1e-9) ? 1 : 0;
        }
        return (int) Math.floor(t.base() + t.perExhibit() * shown + t.perCompletedWing() * wings + t.perCountStep() * steps + 1e-9);
    }

    private static CompletableFuture<Void> run(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        UUID townId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        World[] interior = new World[1];
        int[] cap = new int[1];
        int[] daily = new int[1];
        MuseumPatronsBoxTuning tuning = MuseumPatronsBoxTuning.current();
        return CompletableFuture.supplyAsync(() -> {
            require(plugin != null && home != null && !MuseumPlanGenerator.current().isEmpty(), "setup", "no plugin, default world or plan");
            require(MuseumPatronsBox.cell() != null, "setup", "this layout has no spine origin for the box");
            // 1. The rate by collection size, against the data file's own formula.
            MuseumCatalog catalog = MuseumCatalog.current();
            int total = catalog.totalExhibits();
            List<String> rates = new ArrayList<>();
            int last = -1;
            for (int pieces : new int[] {0, 1, 24, 60, total / 2, total}) {
                TownMuseum m = museumOf(pieces);
                int shown = MuseumPolicy.donatedTotal(m, catalog.wings());
                int wings = MuseumPatronsBox.completedWings(m);
                int got = MuseumPatronsBox.daily(m);
                int want = expectedDaily(tuning, shown, total, wings);
                require(got == want, "rate", shown + " pieces and " + wings + " finished wings give " + got + " coins a day, the file's formula says " + want);
                require(got >= last, "rate", "the rate fell from " + last + " to " + got + " as the collection grew to " + shown);
                require(pieces == 0 ? got == 0 : got > 0, "rate", shown + " pieces give " + got);
                last = got;
                rates.add(shown + " pieces, " + wings + " wings: " + got + "/day (holds " + tuning.cap(got) + ")");
            }
            facts.add("Read from " + MuseumPatronsBoxTuning.sources() + ": " + tuning.describe() + ". Rates: " + rates + ".");
            int sound = com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent.getAssetMap().getIndex(tuning.collectSound());
            require(sound != Integer.MIN_VALUE && sound != com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent.EMPTY_ID, "sound",
                "the collect sound " + tuning.collectSound() + " is not loaded");
            require(com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem.getAssetMap().getAsset(tuning.collectParticle()) != null, "particle",
                "the collect particle " + tuning.collectParticle() + " is not loaded");
            for (MuseumPatronsBoxTuning.State state : tuning.states()) {
                require(com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getIndex(state.block()) >= 0, "states", state.block() + " is not a block here");
            }
            facts.add("Collect sound " + tuning.collectSound() + " (index " + sound + ") and particle " + tuning.collectParticle() + " are loaded; the "
                + tuning.states().size() + " looks are blocks.");
            // The fixture town: 60 pieces on show.
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = new TownRecord(townId, owner, home.getName(), 7168, 128, 7168, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Box Fixture");
            TownMuseum source = museumOf(60);
            TownMuseum museum = town.getMuseum();
            for (MuseumWing wing : catalog.wings()) {
                TownMuseum.WingState from = source.peekWing(wing.id());
                if (from == null) {
                    continue;
                }
                for (var entry : from.donated().entrySet()) {
                    museum.wing(wing.id()).donated().put(entry.getKey(), entry.getValue());
                }
                if (from.completed()) {
                    museum.wing(wing.id()).markCompleted();
                }
            }
            tm.putTown(town);
            // 2. Accrual by day, the cap and a clock that went back, on the live record in one home-thread step.
            long today = VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore());
            daily[0] = MuseumPatronsBox.daily(museum);
            cap[0] = tuning.cap(daily[0]);
            long d = today - 400;
            require(MuseumPatronsBox.accrueTo(museum, d) && museum.patronsCoins() == 0, "accrual", "the first read paid " + museum.patronsCoins() + " (no back pay)");
            MuseumPatronsBox.accrueTo(museum, d);
            require(museum.patronsCoins() == 0, "accrual", "the same day paid twice: " + museum.patronsCoins());
            MuseumPatronsBox.accrueTo(museum, d + 1);
            require(museum.patronsCoins() == daily[0], "accrual", "one day paid " + museum.patronsCoins() + ", the rate is " + daily[0]);
            MuseumPatronsBox.accrueTo(museum, d + 3);
            require(museum.patronsCoins() == 3 * daily[0], "accrual", "three days paid " + museum.patronsCoins());
            MuseumPatronsBox.accrueTo(museum, d + 300);
            require(museum.patronsCoins() == cap[0], "cap", "after 300 days the box holds " + museum.patronsCoins() + ", its cap is " + cap[0]);
            MuseumPatronsBox.accrueTo(museum, d + 301);
            require(museum.patronsCoins() == cap[0], "cap", "a full box grew to " + museum.patronsCoins());
            museum.setPatronsCoins(5);
            MuseumPatronsBox.accrueTo(museum, d + 200);
            require(museum.patronsCoins() == 5 && museum.patronsDay() == d + 200, "clock", "a clock set back paid or did not follow: " + museum.patronsCoins() + " on day " + museum.patronsDay());
            MuseumPatronsBox.accrueTo(museum, d + 202);
            require(museum.patronsCoins() == 5 + 2 * daily[0], "clock", "two days after the clock went back paid " + (museum.patronsCoins() - 5));
            museum.setPatronsCoins(0);
            museum.setPatronsDay(today);
            facts.add("Town " + townId + ": 60 pieces on show, " + daily[0] + " coins a day, the box holds " + cap[0] + ". Accrual: first read 0 (no back pay), 1 day "
                + daily[0] + ", 3 days " + 3 * daily[0] + ", 300 days " + cap[0] + " (the cap), a clock set back paid 0 and the next two days " + 2 * daily[0] + ".");
            return town;
        }, home)
            .thenCompose(town -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
            .thenCompose(world -> {
                interior[0] = world;
                // 3. The block follows the amount: empty, a few, half, brimming.
                int[] amounts = {0, 1, cap[0] / 2, cap[0]};
                CompletableFuture<List<String>> chain = CompletableFuture.completedFuture(new ArrayList<>());
                for (int i = 0; i < amounts.length; i++) {
                    int amount = amounts[i];
                    chain = chain.thenCompose(seen -> setCoins(home, townId, amount)
                        .thenCompose(ignored -> MuseumPatronsBox.refresh(world, townId))
                        .thenCompose(box -> CompletableFuture.supplyAsync(() -> {
                            String block = MuseumPatronsBox.blockAt(world);
                            String want = tuning.states().get(tuning.stateIndex(amount, cap[0])).block();
                            require(want.equals(block), "block", amount + " coins of " + cap[0] + " show " + block + ", expected " + want);
                            seen.add(amount + " -> " + block);
                            return seen;
                        }, world)));
                }
                return chain;
            })
            .thenCompose(seen -> {
                int[] at = MuseumPatronsBox.cell();
                facts.add("The box at " + at[0] + "," + at[1] + "," + at[2] + " shows " + seen + ".");
                // 4. A stranger.
                return setCoins(home, townId, 40);
            })
            .thenCompose(ignored -> {
                MuseumDonations.PackDonor stranger = new MuseumDonations.PackDonor(UUID.randomUUID(), "Stranger", new SimpleItemContainer((short) 18));
                return MuseumPatronsBox.collect(interior[0], stranger, townId).thenCompose(outcome -> coins(home, townId).thenApply(box -> {
                    require(outcome.refusal() != null && stranger.count(COIN) == 0 && box == 40 && !stranger.told.isEmpty(), "stranger",
                        "a stranger's press: " + outcome + ", pack " + stranger.count(COIN) + ", box " + box + ", lines " + stranger.told.size());
                    facts.add("A stranger pressed the box: one line, nothing moved (box 40).");
                    return null;
                }));
            })
            .thenCompose(ignored -> {
                // 5. A member collects every coin.
                MuseumDonations.PackDonor member = new MuseumDonations.PackDonor(owner, "Member", new SimpleItemContainer((short) 18));
                return MuseumPatronsBox.collect(interior[0], member, townId).thenCompose(outcome -> coins(home, townId).thenCompose(box -> {
                    require(outcome.refusal() == null && outcome.collected() == 40 && member.count(COIN) == 40 && box == 0, "collect",
                        outcome + ", pack " + member.count(COIN) + ", box " + box);
                    return CompletableFuture.supplyAsync(() -> MuseumPatronsBox.blockAt(interior[0]), interior[0]).thenApply(block -> {
                        require(tuning.states().get(0).block().equals(block), "collect", "the emptied box shows " + block);
                        facts.add("A member collected 40 of 40 coins into the pack; the box shows " + block + " again.");
                        return null;
                    });
                }));
            })
            .thenCompose(ignored -> setCoins(home, townId, 30))
            .thenCompose(ignored -> {
                // 6. Two members at the same moment.
                MuseumDonations.PackDonor a = new MuseumDonations.PackDonor(owner, "MemberA", new SimpleItemContainer((short) 18));
                MuseumDonations.PackDonor b = new MuseumDonations.PackDonor(owner, "MemberB", new SimpleItemContainer((short) 18));
                CompletableFuture<MuseumPatronsBox.Outcome> fa = MuseumPatronsBox.collect(interior[0], a, townId);
                CompletableFuture<MuseumPatronsBox.Outcome> fb = MuseumPatronsBox.collect(interior[0], b, townId);
                return fa.thenCombine(fb, List::of).thenCompose(pair -> coins(home, townId).thenApply(box -> {
                    int inPacks = a.count(COIN) + b.count(COIN);
                    long ok = pair.stream().filter(o -> o.refusal() == null).count();
                    require(inPacks == 30 && box == 0 && ok == 1, "two at once", "packs " + a.count(COIN) + " + " + b.count(COIN) + ", box " + box + ", " + pair);
                    facts.add("Two members pressed at once: " + a.count(COIN) + " + " + b.count(COIN) + " coins in their packs, box 0, the other was told ("
                        + pair.stream().filter(o -> o.refusal() != null).findFirst().map(MuseumPatronsBox.Outcome::refusal).orElse("") + ").");
                    return null;
                }));
            })
            .thenCompose(ignored -> setCoins(home, townId, 25))
            .thenCompose(ignored -> {
                // 7. A full pack: the coins are owed in the record, none lost, none doubled.
                SimpleItemContainer full = new SimpleItemContainer((short) 1);
                full.addItemStack(new ItemStack(FILLER, 1));
                MuseumDonations.PackDonor member = new MuseumDonations.PackDonor(owner, "FullPack", full);
                return MuseumPatronsBox.collect(interior[0], member, townId).thenCompose(outcome -> CompletableFuture.supplyAsync(() -> {
                    TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
                    TownMuseum museum = town.getMuseum();
                    int owed = owedCoins(museum, owner);
                    require(outcome.owed() == 25 && member.count(COIN) == 0 && owed == 25 && museum.patronsCoins() == 0, "full pack",
                        outcome + ", pack " + member.count(COIN) + ", owed in the record " + owed + ", box " + museum.patronsCoins());
                    facts.add("A full pack: 0 in the pack, 25 owed in the record (" + museum.owedCount(owner.toString()) + " stack), box 0.");
                    // 8. The dawn pass itself (MuseumPatronsBox.Dawn's body for one town) on the next day, galleries awake.
                    TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
                    long today = VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore());
                    museum.setPatronsDay(today);
                    MuseumPatronsBox.Box dawn = MuseumPatronsBox.dawnTown(tm, town, today + 1);
                    require(dawn.coins() == daily[0] && museum.patronsCoins() == daily[0], "dawn", "the dawn of the next day left " + museum.patronsCoins() + ", the rate is " + daily[0]);
                    return dawn;
                }, home)).thenCompose(dawn -> CompletableFuture.supplyAsync(() -> {
                    // The dawn pass queued its block write on the interior before this read.
                    String block = MuseumPatronsBox.blockAt(interior[0]);
                    String want = tuning.states().get(dawn.state()).block();
                    require(want.equals(block), "dawn", "after the dawn the box shows " + block + ", expected " + want);
                    facts.add("The dawn pass of the next day put " + dawn.coins() + " coins in the box and the awake galleries show " + block + ".");
                    return null;
                }, interior[0])).thenCompose(afterDawn -> CompletableFuture.supplyAsync(() -> {
                    TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
                    TownMuseum museum = town.getMuseum();
                    // Left for the twin: a half-full box and the owed stack.
                    museum.setPatronsCoins(cap[0] / 2);
                    museum.setPatronsDay(VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore()));
                    AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).updateTown(town);
                    return cap[0] / 2;
                }, home));
            })
            .thenCompose(half -> MuseumPatronsBox.refresh(interior[0], townId).thenCompose(box -> CompletableFuture.supplyAsync(() -> {
                String block = MuseumPatronsBox.blockAt(interior[0]);
                AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).saveToDisk();
                try {
                    Files.createDirectories(marker().getParent());
                    Files.writeString(marker(), townId + "\n" + owner + "\n" + half + "\n" + block + "\n", StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("marker: " + e.getMessage());
                }
                facts.add("Left for the restart: " + half + " coins in the box showing " + block + ", 25 coins owed.");
                return null;
            }, interior[0])));
    }

    static int owedCoins(TownMuseum museum, UUID player) {
        // Read without taking: a snapshot's owed list is taken, the live record is untouched.
        TownMuseum copy = museum.snapshot();
        int coins = 0;
        for (String text : copy.takeOwed(player.toString())) {
            ItemStack stack = MuseumStacks.decode(text);
            if (stack != null && COIN.equals(stack.getItemId())) {
                coins += stack.getQuantity();
            }
        }
        return coins;
    }

    private static CompletableFuture<Void> setCoins(World home, UUID townId, int coins) {
        return CompletableFuture.runAsync(() -> {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get());
            TownRecord town = tm.getTown(townId);
            TownMuseum museum = town.getMuseum();
            museum.setPatronsCoins(coins);
            museum.setPatronsDay(VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore()));
            tm.markDirty(town);
        }, home);
    }

    private static CompletableFuture<Integer> coins(World home, UUID townId) {
        return CompletableFuture.supplyAsync(() -> AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get())
            .getTown(townId).getMuseum().patronsCoins(), home);
    }

    /** {@code museumboxafter}: the twin, after a restart in the same folder. */
    static final class After extends AbstractAsyncCommand {
        After() {
            super("museumboxafter", "Museum Patrons' Box after a restart: coins, owed stack and the box block read back");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            List<String> facts = new ArrayList<>();
            return after(facts).orTimeout(90, TimeUnit.SECONDS).handle((done, error) -> {
                report.accept(error == null ? AFTER + "PASS. " + String.join(" ", facts)
                    : AFTER + "FAIL at " + rootMessage(error) + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }

        private static CompletableFuture<Void> after(List<String> facts) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            World home = Universe.get().getDefaultWorld();
            List<String> lines;
            try {
                lines = Files.readAllLines(marker(), StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                return CompletableFuture.failedFuture(new IllegalStateException("marker: run museumbox first in this folder (" + e.getMessage() + ")"));
            }
            UUID townId = UUID.fromString(lines.get(0).trim());
            UUID owner = UUID.fromString(lines.get(1).trim());
            int half = Integer.parseInt(lines.get(2).trim());
            String block = lines.get(3).trim();
            World loaded = MuseumInteriorService.loadedInterior(townId);
            return CompletableFuture.supplyAsync(() -> {
                TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin).getTown(townId);
                require(town != null, "record", "the fixture town is gone");
                TownMuseum museum = town.getMuseum();
                int owed = owedCoins(museum, owner);
                require(museum.patronsCoins() >= half && owed == 25, "record", "after the restart the box holds " + museum.patronsCoins() + " (left " + half
                    + ") and " + owed + " coins are owed (left 25)");
                facts.add("The record after the restart: " + museum.patronsCoins() + " coins in the box (left " + half + "), 25 coins owed, day " + museum.patronsDay() + ".");
                return null;
            }, home)
                .thenCompose(ignored -> loaded != null ? CompletableFuture.completedFuture(loaded)
                    : MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
                .thenCompose(world -> CompletableFuture.supplyAsync(() -> {
                    String now = MuseumPatronsBox.blockAtLoading(world);
                    require(block.equals(now), "block", "the box shows " + now + " after the restart, it showed " + block);
                    facts.add("The box block read back " + (loaded != null ? "in the interior the server loaded at start" : "right after the open")
                        + ", before any refresh: " + now + ".");
                    return world;
                }, world))
                .thenCompose(world -> MuseumPatronsBox.refresh(world, townId).thenApply(box -> {
                    facts.add("Brought up to date: " + box.coins() + " coins, state " + box.state() + ".");
                    return null;
                }));
        }
    }

    /** Player, inside the galleries: puts coins in the box of these galleries (the kill test). */
    static final class Fill extends AbstractAsyncCommand {
        Fill() {
            super("museumboxfill", "Museum Patrons' Box: put 40 coins in the box of the galleries the caller stands in");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            World world = player == null || !player.isValid() ? null : player.getStore().getExternalData().getWorld();
            UUID townId = world == null ? null : MuseumInteriorService.townIdOf(world);
            World home = townId == null ? null : MuseumInteriorService.homeOf(townId);
            if (home == null) {
                report.accept(READ + "FAIL at setup: stand inside a town's galleries.");
                return CompletableFuture.completedFuture(null);
            }
            return setCoins(home, townId, 40).thenCompose(ignored -> MuseumPatronsBox.refresh(world, townId))
                .orTimeout(30, TimeUnit.SECONDS).handle((box, error) -> {
                    report.accept(error == null ? READ + "filled: " + box.coins() + " coins in the box, state " + box.state() : READ + "FAIL at " + error);
                    return null;
                });
        }
    }

    /** Player, inside the galleries: the box block's own handler for the caller. */
    static final class Collect extends AbstractAsyncCommand {
        Collect() {
            super("museumboxcollect", "Museum Patrons' Box: the box's own Use handler for the caller");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            World world = player == null || !player.isValid() ? null : player.getStore().getExternalData().getWorld();
            UUID townId = world == null ? null : MuseumInteriorService.townIdOf(world);
            if (townId == null) {
                report.accept(READ + "FAIL at setup: stand inside a town's galleries.");
                return CompletableFuture.completedFuture(null);
            }
            return CompletableFuture.supplyAsync(() -> {
                PlayerRef playerRef = player.getStore().getComponent(player, PlayerRef.getComponentType());
                return MuseumPatronsBox.collect(world, new MuseumDonations.PlayerDonor(player, playerRef), townId);
            }, world).thenCompose(f -> f).orTimeout(30, TimeUnit.SECONDS).handle((outcome, error) -> {
                report.accept(error == null ? READ + "collected " + outcome : READ + "FAIL at " + error);
                return null;
            });
        }
    }

    /** Player, anywhere: coins carried, coins in the box of the caller's galleries (or own town) and coins owed. */
    static final class ReadState extends AbstractAsyncCommand {
        ReadState() {
            super("museumboxread", "Museum Patrons' Box: coins carried, in the box and owed to the caller");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            if (player == null || !player.isValid()) {
                report.accept(READ + "FAIL at setup: type this as a player.");
                return CompletableFuture.completedFuture(null);
            }
            World world = player.getStore().getExternalData().getWorld();
            return CompletableFuture.supplyAsync(() -> {
                Store<EntityStore> store = world.getEntityStore().getStore();
                PlayerRef playerRef = store.getComponent(player, PlayerRef.getComponentType());
                ItemContainer all = InventoryComponent.getCombined(store, player, InventoryComponent.Hotbar.getComponentType(),
                    InventoryComponent.Storage.getComponentType(), InventoryComponent.Backpack.getComponentType());
                int carried = InventoryMaterials.count(all, COIN);
                UUID townId = MuseumInteriorService.townIdOf(world);
                if (townId == null) {
                    var tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, AetherhavenPlugin.get());
                    var town = com.hexvane.aetherhaven.town.TownPlayerResolution.resolveActiveTown(world, store, player, tm);
                    townId = town == null ? null : town.getTownId();
                }
                return new Object[] {carried, townId, playerRef.getUuid()};
            }, world).thenCompose(read -> {
                UUID townId = (UUID) read[1];
                World home = townId == null ? null : MuseumInteriorService.homeOf(townId);
                if (home == null) {
                    return CompletableFuture.completedFuture("carried " + read[0] + " coins; no town");
                }
                return CompletableFuture.supplyAsync(() -> {
                    TownMuseum museum = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId).getMuseum();
                    return "carried " + read[0] + " coins; box " + museum.patronsCoins() + "; owed " + owedCoins(museum, (UUID) read[2]) + " (town " + townId + ")";
                }, home);
            }).orTimeout(30, TimeUnit.SECONDS).handle((line, error) -> {
                report.accept(error == null ? READ + line : READ + "FAIL at " + error);
                return null;
            });
        }
    }
}
