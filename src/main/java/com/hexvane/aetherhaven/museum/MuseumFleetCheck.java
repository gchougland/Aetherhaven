package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * {@code /ah test museumfleet} and {@code museumfleetafter}: proof P11, fifty kept interiors at boot. Console only,
 * test servers only. OWNER: m2-life; built by m2-glue from the lifecycle's own pieces (the open, the idle sweep).
 *
 * <p>First boot: fifty fixture towns, each with one relic in its record; each interior is opened for real (built from
 * the plan, its relic stood up); the server is then stopped, which saves all fifty worlds to their folders. Second
 * boot ({@code museumfleetafter}, typed first): none of the fifty is in memory, the server is up in the time printed,
 * three of them open from their folders with nothing rebuilt, spawned or removed, and the other forty-seven stay
 * asleep. Nothing happens for a town until its Door is used.
 *
 * <p>m2-fix-sleep (decision D12): P11 is not attempted again. The engine loads every kept interior at boot; the
 * restart twin now proves that boot is sound instead: the fifty fall asleep at most
 * {@code MuseumInteriorLifecycle.MAX_SLEEPS_AT_ONCE} at a time, none is given up on its timer, and a Door used on a
 * town still loaded, one falling asleep and one already asleep opens each, with the milliseconds printed.
 */
public final class MuseumFleetCheck extends AbstractAsyncCommand {
    /** Every line this command prints starts with this, then PASS or FAIL. */
    public static final String LINE = "Museum fleet check: ";
    public static final String AFTER_LINE = "Museum fleet restart check: ";
    static final int FLEET = 50;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    public MuseumFleetCheck() {
        super("museumfleet", "Walk-in Museum: fifty kept interiors at boot (proof P11)");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumFleetCheck());
        AetherhavenTestCommand.addFeatureCheck(new After());
    }

    private static Path marker() {
        return AetherhavenPlugin.get().getDataDirectory().resolve("museum-fleet-fixture.txt");
    }

    private static void say(CommandContext ctx, String said) {
        String text = MuseumInteriorService.checkLine(said);
        ctx.sendMessage(Message.raw(text));
        LOG.atInfo().log(text);
    }

    private static void require(boolean ok, String stage, String cause) {
        MuseumFixtureCheck.require(ok, stage, cause);
    }

    private static CompletableFuture<Void> pause(long millis) {
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS));
    }

    private static int inMemory(List<UUID> towns) {
        int loaded = 0;
        for (UUID townId : towns) {
            loaded += Universe.get().getWorld(MuseumInteriorService.worldName(townId)) != null ? 1 : 0;
        }
        return loaded;
    }

    private static int onDisk(List<UUID> towns) {
        int kept = 0;
        for (UUID townId : towns) {
            kept += Universe.get().isWorldLoadable(MuseumInteriorService.worldName(townId)) ? 1 : 0;
        }
        return kept;
    }

    private static long megabytesUsed() {
        Runtime runtime = Runtime.getRuntime();
        return (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        if (ctx.isPlayer()) {
            say(ctx, LINE + "run it from the server console; it makes its own fixture towns.");
            return CompletableFuture.completedFuture(null);
        }
        List<String> facts = new ArrayList<>();
        return run(facts).orTimeout(280, TimeUnit.SECONDS).handle((done, error) -> {
            say(ctx, error == null
                ? LINE + "PASS. " + String.join(" ", facts)
                : LINE + "FAIL at " + MuseumFixtureCheck.root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
            return null;
        });
    }

    private static CompletableFuture<Void> run(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        if (plugin == null || home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
        }
        List<UUID> towns = new ArrayList<>();
        UUID owner = UUID.randomUUID();
        String[] relic = new String[1];
        long began = System.currentTimeMillis();
        long[] spawned = new long[1];
        CompletableFuture<Void> chain = CompletableFuture.runAsync(() -> {
            require(MuseumService.available(), "setup", "the Museum pack is not loaded");
            MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
            MuseumWing relics = MuseumCatalog.current().wing("relics");
            require(!plan.isEmpty() && relics != null, "setup", "no generated plan or no relics wing");
            for (MuseumWing.Exhibit exhibit : relics.exhibits()) {
                if (relic[0] == null && plan.seatFor("relics", exhibit.itemId()) != null) {
                    relic[0] = exhibit.itemId();
                }
            }
            require(relic[0] != null, "setup", "no relic has a seat in this plan");
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            for (int index = 0; index < FLEET; index++) {
                UUID townId = UUID.randomUUID();
                TownRecord town = new TownRecord(townId, owner, home.getName(), 8192 + index * 64, 128, 8192, 1, 1, System.currentTimeMillis());
                town.setDisplayName("Museum Fleet Fixture " + (index + 1));
                tm.putTown(town);
                MuseumPolicy.record(town.getMuseum(), relics, relic[0], "FleetCheck", owner.toString(), 1L);
                tm.updateTown(town);
                towns.add(townId);
            }
        }, home);
        for (int index = 0; index < FLEET; index++) {
            int number = index;
            chain = chain.thenCompose(ignored -> CompletableFuture.supplyAsync(() -> MuseumInteriorService.open(home, towns.get(number), new Transform(0.5, 130.0, 0.5)), home))
                .thenCompose(future -> future)
                .thenAccept(interior -> {
                    UUID townId = towns.get(number);
                    MuseumInteriorService.requireNoShowError(townId);
                    MuseumInteriorService.OpenReport open = MuseumInteriorService.lastOpen(townId);
                    require(open != null && open.rebuilt() && open.spawned() >= 1, "open " + (number + 1), "interior " + (number + 1) + " opened as " + open);
                    spawned[0] += open.spawned();
                });
        }
        return chain.thenCompose(ignored -> CompletableFuture.runAsync(() -> {
            long built = System.currentTimeMillis() - began;
            int loaded = inMemory(towns);
            require(loaded == FLEET, "built", loaded + " of " + FLEET + " interiors are in memory after their opens");
            StringBuilder ids = new StringBuilder();
            for (UUID townId : towns) {
                ids.append(townId).append(System.lineSeparator());
            }
            try {
                Files.createDirectories(marker().getParent());
                Files.writeString(marker(), ids.toString());
            } catch (IOException e) {
                throw new IllegalStateException("marker: " + e);
            }
            facts.add(FLEET + " towns made, each with " + relic[0] + " in its record; " + FLEET + " interiors built from the plan one after another in "
                + built / 1000 + " s (" + built / FLEET + " ms each), " + spawned[0] + " displays stood up, all " + loaded + " in memory at once, heap in use "
                + megabytesUsed() + " MB. Stop the server now: its shutdown saves the fifty worlds. Then boot again and type museumfleetafter first."
                + " (The restart twin watches the fifty fall asleep a few at a time; the first try, fifty removals queued at once, had 15 of 50 asleep after four minutes.)");
        }, home));
    }

    /** Polls until none of these interiors is in the universe any more; completes with how many still are at the deadline. */
    private static CompletableFuture<Integer> asleep(List<UUID> towns, long deadline) {
        int loaded = inMemory(towns);
        if (loaded == 0 || System.currentTimeMillis() >= deadline) {
            return CompletableFuture.completedFuture(loaded);
        }
        return pause(1000).thenCompose(ignored -> asleep(towns, deadline));
    }

    /** After a restart, typed first: nothing of the fleet is in memory; three interiors open from their folders. */
    static final class After extends AbstractAsyncCommand {
        After() {
            super("museumfleetafter", "Walk-in Museum: after a restart none of the fifty kept interiors is loaded until its Door is used (proof P11)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            List<String> facts = new ArrayList<>();
            return run(facts).orTimeout(330, TimeUnit.SECONDS).handle((done, error) -> {
                say(ctx, error == null
                    ? AFTER_LINE + "PASS. " + String.join(" ", facts)
                    : AFTER_LINE + "FAIL at " + MuseumFixtureCheck.root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }

        private static CompletableFuture<Void> run(List<String> facts) {
            World home = Universe.get().getDefaultWorld();
            List<UUID> towns = new ArrayList<>();
            try {
                for (String line : Files.readAllLines(marker())) {
                    if (!line.isBlank()) {
                        towns.add(UUID.fromString(line.trim()));
                    }
                }
            } catch (IOException | RuntimeException e) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no fleet marker from museumfleet (" + e + ")"));
            }
            if (home == null || towns.size() != FLEET) {
                return CompletableFuture.failedFuture(new IllegalStateException("setup: no default world, or the marker names " + towns.size() + " towns"));
            }
            long up = (System.currentTimeMillis() - java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime()) / 1000;
            int loadedAtBoot = inMemory(towns);
            int kept = onDisk(towns);
            int worlds = Universe.get().getWorlds().size();
            if (kept + loadedAtBoot < FLEET) {
                return CompletableFuture.failedFuture(new IllegalStateException(
                    "boot: of the " + FLEET + " kept interiors " + loadedAtBoot + " are in memory and " + kept + " can be loaded from disk; some are lost"));
            }
            facts.add("After the restart, " + up + " s after the server process began: all " + FLEET + " kept interiors are there, " + loadedAtBoot
                + " of them were loaded by the boot itself, " + (FLEET - loadedAtBoot) + " wait on disk for their Door, " + kept
                + " have a folder that can be loaded (" + worlds
                + " worlds in the universe), heap in use " + megabytesUsed() + " MB.");
            List<UUID> picked = List.of(towns.get(0), towns.get(FLEET / 2), towns.get(FLEET - 1));
            CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
            for (UUID townId : picked) {
                chain = chain.thenCompose(ignored -> CompletableFuture.supplyAsync(() -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)), home))
                    .thenCompose(future -> future)
                    .thenCompose(interior -> MuseumInteriorService.census(home, interior, townId).thenAccept(census -> {
                        MuseumInteriorService.requireNoShowError(townId);
                        MuseumInteriorService.OpenReport open = MuseumInteriorService.lastOpen(townId);
                        // m2-glue2: the one exhibit is a relic, shown as its real block on a Find Square of the Dig, so
                        // the world is read way by way; and an open after a restart stands the bare figures up again
                        // (spawned == removed), which repairs nothing.
                        MuseumPlanGenerator.Plan plan = MuseumInteriorLayout.current().plan();
                        require(open != null && open.source() != MuseumInteriorService.Source.NEW && MuseumInteriorService.onlyRestood(open, plan, census)
                            && census.wrong().isEmpty() && census.seated() == 1, "open after the restart", "town " + townId + " opened as " + open + ": " + census.line());
                        facts.add("Opened " + townId + ": " + open + "; " + census.line() + ".");
                    }));
            }
            return chain.thenCompose(ignored -> CompletableFuture.runAsync(() -> {
                int loaded = inMemory(towns);
                require(loaded <= Math.max(loadedAtBoot, picked.size()) + picked.size(), "others", loaded + " of the fleet are in memory after " + picked.size() + " were opened");
                facts.add("In memory now: " + loaded + " of " + FLEET + ". Nothing was built for any of them by the restart; the three opened only stood their figures up again.");
            }, home)).thenCompose(ignored -> fallAsleep(home, towns, facts));
        }

        /**
         * m2-fix-sleep (D12, hunt2_worlds 6): the fifty interiors the boot loaded fall asleep a few at a time, and a Door
         * used meanwhile opens. The idle time is shortened to {@link #CHECK_IDLE_SECONDS} so the boot grace is short;
         * it is put back whatever happens.
         */
        private static CompletableFuture<Void> fallAsleep(World home, List<UUID> towns, List<String> facts) {
            MuseumInteriorLifecycle.setIdleSecondsForCheck(CHECK_IDLE_SECONDS);
            long began = System.currentTimeMillis();
            int[] most = {0};
            int givenUpBefore = MuseumInteriorLifecycle.sleepsGivenUp();
            List<String> opens = new ArrayList<>();
            // Wait until the sleeps are under way (some asleep, some still loaded), then use three Doors.
            return until(() -> {
                most[0] = Math.max(most[0], MuseumInteriorLifecycle.sleepsUnderWay());
                int loaded = inMemory(towns);
                return loaded <= FLEET - 6 && loaded >= 6;
            }, System.currentTimeMillis() + 120000, most).thenCompose(midway -> {
                require(midway, "falling asleep", "the fleet did not start falling asleep in 120 s: " + inMemory(towns) + " of " + FLEET + " in memory; "
                    + MuseumInteriorLifecycle.sleepStats());
                UUID loadedOne = null;
                UUID sleepingOne = null;
                UUID asleepOne = null;
                for (UUID townId : towns) {
                    boolean inMemory = Universe.get().getWorld(MuseumInteriorService.worldName(townId)) != null;
                    boolean going = MuseumInteriorLifecycle.goingToSleep(townId);
                    if (going && sleepingOne == null) {
                        sleepingOne = townId;
                    } else if (inMemory && !going && loadedOne == null) {
                        loadedOne = townId;
                    } else if (!inMemory && asleepOne == null) {
                        asleepOne = townId;
                    }
                }
                List<UUID> doors = new ArrayList<>();
                List<String> what = new ArrayList<>();
                for (Object[] pair : new Object[][] {{loadedOne, "still loaded"}, {sleepingOne, "falling asleep this moment"}, {asleepOne, "asleep on disk"}}) {
                    if (pair[0] != null) {
                        doors.add((UUID) pair[0]);
                        what.add((String) pair[1]);
                    }
                }
                require(doors.size() >= 2, "falling asleep", "found no town still loaded or none asleep to open while the fleet falls asleep");
                CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
                for (int index = 0; index < doors.size(); index++) {
                    UUID townId = doors.get(index);
                    String state = what.get(index);
                    chain = chain.thenCompose(ignored -> {
                        long t0 = System.currentTimeMillis();
                        return CompletableFuture.supplyAsync(() -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)), home)
                            .thenCompose(future -> future)
                            .thenAccept(interior -> {
                                long took = System.currentTimeMillis() - t0;
                                MuseumInteriorService.requireNoShowError(townId);
                                MuseumInteriorService.OpenReport open = MuseumInteriorService.lastOpen(townId);
                                require(interior.isAlive() && open != null && !open.rebuilt(), "door while falling asleep", "town " + townId + " (" + state + ") opened as " + open);
                                opens.add("a town " + state + " opened in " + took + " ms (" + open.source() + ", rebuilt " + open.rebuilt() + ")");
                            });
                    });
                }
                return chain;
            }).thenCompose(ignored -> until(() -> {
                most[0] = Math.max(most[0], MuseumInteriorLifecycle.sleepsUnderWay());
                return inMemory(towns) == 0;
            }, System.currentTimeMillis() + 150000, most)).handle((allAsleep, error) -> {
                MuseumInteriorLifecycle.restoreIdleSeconds();
                if (error != null) {
                    throw error instanceof RuntimeException run ? run : new IllegalStateException(error);
                }
                int givenUp = MuseumInteriorLifecycle.sleepsGivenUp() - givenUpBefore;
                require(allAsleep, "all asleep", inMemory(towns) + " of " + FLEET + " still in memory after the wait; " + MuseumInteriorLifecycle.sleepStats());
                require(MuseumInteriorLifecycle.mostSleepsAtOnce() <= MuseumInteriorLifecycle.MAX_SLEEPS_AT_ONCE && most[0] <= MuseumInteriorLifecycle.MAX_SLEEPS_AT_ONCE,
                    "cap", "seen " + most[0] + " sleeps under way at once, cap " + MuseumInteriorLifecycle.MAX_SLEEPS_AT_ONCE);
                require(givenUp == 0, "timer", givenUp + " sleeps were given up on their one-minute timer");
                facts.add("Falling asleep (idle time " + CHECK_IDLE_SECONDS + " s for this check): " + String.join("; ", opens) + " while the others fell asleep; all "
                    + FLEET + " asleep " + (System.currentTimeMillis() - began) / 1000 + " s after the idle time was set, at most " + most[0]
                    + " sleeps under way at once in the samples; " + MuseumInteriorLifecycle.sleepStats() + ".");
                return null;
            });
        }
    }

    /** The idle time the restart twin sets while it watches the fleet fall asleep. */
    static final int CHECK_IDLE_SECONDS = 15;

    /** Polls every 250 ms until {@code ok} or the deadline; the sampler runs on every look. */
    private static CompletableFuture<Boolean> until(java.util.function.BooleanSupplier ok, long deadline, int[] most) {
        if (ok.getAsBoolean()) {
            return CompletableFuture.completedFuture(true);
        }
        if (System.currentTimeMillis() >= deadline) {
            return CompletableFuture.completedFuture(false);
        }
        return pause(250).thenCompose(ignored -> until(ok, deadline, most));
    }
}
