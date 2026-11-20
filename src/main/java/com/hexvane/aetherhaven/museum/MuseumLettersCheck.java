package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.mail.MailService;
import com.hexvane.aetherhaven.mail.TownMail;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The fixer wave's checks for the Curator's letters reach the player and the Placard buttons work (the check museumletters).
 * Owner: m2-fix-letters. It adds its test commands inside {@link #register} with
 * {@code AetherhavenTestCommand.addFeatureCheck(...)}; MuseumBootstrap already calls this.
 *
 * <p>{@code /ah test museumletters}:
 * <ul>
 * <li>from the console: a fixture town and its galleries; from the galleries' own thread the three kinds of museum event
 *     (the first piece, a Count step, a wing complete) are routed to the mail twice each for a member, once for a
 *     stranger; the member's box in the town's home world then holds each letter exactly once, the stranger nothing;</li>
 * <li>as a player standing inside a town's galleries (decision D8, the real path): the player's own pack is the donor
 *     of one Prep Desk placing of a whole small wing and enough other pieces to pass the Count's first step, through
 *     {@link MuseumDonations#useCrate}; the events it posts reach the mail as any placing's do, and the player's box is
 *     read: the first piece, the first Count step and that wing each arrive once and only once.</li>
 * </ul>
 */
public final class MuseumLettersCheck {
    static final String PREFIX = "Museum letters check: ";
    private static final List<String> SMALL_WINGS = List.of("library", "wardrobe", "trophies");

    private MuseumLettersCheck() {}

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new Letters());
    }

    static final class Letters extends AbstractAsyncCommand {
        Letters() {
            super("museumletters", "Walk-in Museum: the Curator's letters reach the town's mailbox from the galleries, each once");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = MuseumFixtureCheck.reporter(ctx);
            List<String> facts = new ArrayList<>();
            CompletableFuture<Void> work;
            if (ctx.isPlayer()) {
                Ref<EntityStore> ref = ctx.senderAsPlayerRef();
                World world = ref != null && ref.isValid() ? ref.getStore().getExternalData().getWorld() : null;
                UUID townId = world == null ? null : MuseumInteriorService.townIdOf(world);
                if (townId == null) {
                    report.accept(PREFIX + "FAIL run it from the console, or as a player standing inside a town's galleries.");
                    return CompletableFuture.completedFuture(null);
                }
                work = player(world, ref, townId, facts);
            } else {
                work = console(facts);
            }
            return work.orTimeout(90, TimeUnit.SECONDS).handle((done, error) -> {
                report.accept(error == null
                    ? PREFIX + "PASS. " + String.join(" ", facts)
                    : PREFIX + "FAIL at " + MuseumFixtureCheck.root(error).getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
                return null;
            });
        }
    }

    // ------------------------------------------------------------------------------------------------ console

    private static CompletableFuture<Void> console(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        if (plugin == null || home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no plugin or no default world"));
        }
        UUID townId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        World[] interior = new World[1];
        return CompletableFuture.supplyAsync(() -> {
            require(MuseumService.available(), "setup", "the Museum pack is not loaded");
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = new TownRecord(townId, owner, home.getName(), 6144, 128, 6144, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Letters Fixture");
            tm.putTown(town);
            return town;
        }, home)
            .thenCompose(town -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
            .thenCompose(world -> {
                interior[0] = world;
                return CompletableFuture.runAsync(() -> {
                    require(!world.getName().equals(home.getName()), "setup", "the galleries are the home world");
                    for (int round = 0; round < 2; round++) {
                        for (CuriosityEvents.Event event : threeEvents(townId, owner, "library")) {
                            MailService.route(event);
                        }
                    }
                    for (CuriosityEvents.Event event : threeEvents(townId, stranger, "library")) {
                        MailService.route(event);
                    }
                }, world);
            })
            .thenCompose(ignored -> later(home, 1500))
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                Map<String, Integer> member = museumLetters(home, townId, owner);
                Map<String, Integer> other = museumLetters(home, townId, stranger);
                require(Integer.valueOf(1).equals(member.get("museum_first_piece")), "first piece", "member box " + member);
                require(Integer.valueOf(1).equals(member.get("museum_count_1")), "count step", "member box " + member);
                require(Integer.valueOf(1).equals(member.get("museum_wing_library")), "wing", "member box " + member);
                require(member.size() == 3, "only these", "member box " + member);
                require(other.isEmpty(), "stranger", "a stranger's box holds " + other);
                facts.add("Routed from " + interior[0].getName() + " to the town's home world " + home.getName()
                    + ", each event twice: member box " + member + "; a stranger got " + other.size() + " letters.");
                return null;
            }, home));
    }

    // ------------------------------------------------------------------------------------------------ player

    private static CompletableFuture<Void> player(World interior, Ref<EntityStore> ref, UUID townId, List<String> facts) {
        // The player's components are read on the galleries' own thread.
        return CompletableFuture.supplyAsync(() -> ref.isValid() ? ref.getStore().getComponent(ref, PlayerRef.getComponentType()) : null, interior)
            .thenCompose(playerRef -> player(interior, playerRef, townId, facts));
    }

    private static CompletableFuture<Void> player(World interior, PlayerRef playerRef, UUID townId, List<String> facts) {
        World home = MuseumInteriorService.homeOf(townId);
        if (home == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no loaded world holds this town"));
        }
        if (playerRef == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("setup: no player"));
        }
        UUID uuid = playerRef.getUuid();
        String name = playerRef.getUsername();
        SimpleItemContainer pack = new SimpleItemContainer((short) 54);
        String[] wingBox = new String[1];
        java.util.concurrent.atomic.AtomicReference<Map<String, Integer>> before = new java.util.concurrent.atomic.AtomicReference<>(Map.of());
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        return CompletableFuture.supplyAsync(() -> {
            TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
            require(town != null && town.hasMemberOrOwner(uuid), "setup", "the player is not a member of this town");
            TownMuseum museum = town.peekMuseum();
            before.set(museumLetters(home, townId, uuid));
            // A small wing whose every piece is still missing and has a seat here: placing it completes the wing.
            Set<String> chosen = new LinkedHashSet<>();
            for (String wingId : SMALL_WINGS) {
                MuseumWing wing = MuseumCatalog.current().wing(wingId);
                if (wing == null || wing.exhibits().isEmpty()) {
                    continue;
                }
                boolean all = true;
                List<String> ids = new ArrayList<>();
                for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                    String id = exhibit.itemId();
                    boolean free = (museum == null || museum.donation(wingId, id) == null) && plan.seatFor(wingId, id) != null
                        && Item.getAssetMap().getAsset(id) != null;
                    all &= free;
                    ids.add(id);
                }
                if (all) {
                    wingBox[0] = wingId;
                    chosen.addAll(ids);
                    break;
                }
            }
            require(wingBox[0] != null, "setup", "no small wing is wholly missing in this town");
            // Then other missing pieces, enough to pass the Count's first step (about one piece in twelve).
            int shown = 0;
            for (MuseumSeat seat : plan.seats()) {
                if (seat.itemId() != null && museum != null && museum.donation(seat.wingId(), seat.itemId()) != null) {
                    shown++;
                }
            }
            int target = Math.min(50, Math.max(chosen.size(), 30 - shown));
            for (MuseumSeat seat : plan.seats()) {
                if (chosen.size() >= target) {
                    break;
                }
                String id = seat.itemId();
                if (id == null || chosen.contains(id) || SMALL_WINGS.contains(seat.wingId()) || Item.getAssetMap().getAsset(id) == null
                    || (museum != null && museum.donation(seat.wingId(), id) != null)) {
                    continue;
                }
                chosen.add(id);
            }
            for (String id : chosen) {
                pack.addItemStack(new ItemStack(id, 1));
            }
            return chosen.size();
        }, home)
            .thenCompose(count -> {
                facts.add("Before: " + name + "'s museum letters " + before.get() + ". Prep Desk placing of " + count + " pieces (the whole "
                    + wingBox[0] + " wing) in " + interior.getName() + " by " + name + ".");
                MuseumDonations.PackDonor donor = new MuseumDonations.PackDonor(uuid, name, pack);
                return CompletableFuture.supplyAsync(() -> MuseumDonations.useCrate(interior, donor), interior).thenCompose(f -> f);
            })
            .thenCompose(result -> {
                facts.add("The desk said " + result.kind() + ".");
                return later(home, 2500);
            })
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                Map<String, Integer> after = museumLetters(home, townId, uuid);
                require(Integer.valueOf(1).equals(after.get("museum_first_piece")), "first piece", "box " + after);
                require(Integer.valueOf(1).equals(after.get("museum_count_1")), "count step", "box " + after);
                require(Integer.valueOf(1).equals(after.get("museum_wing_" + wingBox[0])), "wing", "box " + after);
                for (Map.Entry<String, Integer> entry : after.entrySet()) {
                    require(entry.getValue() == 1, "once", entry.getKey() + " arrived " + entry.getValue() + " times");
                }
                facts.add("After, in the box of " + name + " in " + home.getName() + ": " + after + ".");
                return null;
            }, home))
            .thenCompose(ignored -> CompletableFuture.runAsync(() -> {
                // The same events again from the galleries' thread: a letter is sent once.
                for (CuriosityEvents.Event event : threeEvents(townId, uuid, wingBox[0])) {
                    MailService.route(event);
                }
            }, interior))
            .thenCompose(ignored -> later(home, 1500))
            .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> {
                Map<String, Integer> again = museumLetters(home, townId, uuid);
                for (Map.Entry<String, Integer> entry : again.entrySet()) {
                    require(entry.getValue() == 1, "again", entry.getKey() + " arrived " + entry.getValue() + " times");
                }
                facts.add("The same three events routed again from the galleries: still " + again + ".");
                return null;
            }, home));
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private static List<CuriosityEvents.Event> threeEvents(UUID townId, UUID player, String wingId) {
        return List.of(
            new CuriosityEvents.Event(CuriosityEvents.MUSEUM_DONATED, townId, player, Map.of("wingId", wingId, "itemId", "check")),
            new CuriosityEvents.Event(CuriosityEvents.MUSEUM_COUNT_STEP, townId, player, Map.of("setPiece", "core_count", "stage", "1")),
            new CuriosityEvents.Event(CuriosityEvents.MUSEUM_WING_COMPLETED, townId, player, Map.of("wingId", wingId))
        );
    }

    /** Home thread. The museum letters in this player's box of this town, by id, with how many times each is there. */
    private static Map<String, Integer> museumLetters(World home, UUID townId, UUID player) {
        TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(home, AetherhavenPlugin.get()).getTown(townId);
        Map<String, Integer> out = new TreeMap<>();
        TownMail mail = town == null ? null : town.peekMail();
        TownMail.Box box = mail == null ? null : mail.peekBox(player.toString());
        if (box == null) {
            return out;
        }
        for (TownMail.Entry entry : box.letters()) {
            if (entry.letterId().startsWith("museum_")) {
                out.merge(entry.letterId(), 1, Integer::sum);
            }
        }
        return out;
    }

    private static CompletableFuture<Void> later(World world, long millis) {
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS, world));
    }

    private static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }
}
