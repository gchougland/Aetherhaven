package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The fixer wave's checks for nothing lost and nothing doubled on a placing, a take-back or at the Prep Desk.
 * Owner: m2-fix-give. Registered from MuseumBootstrap through {@link #register}. All three are typed by a REAL player
 * (a console donor has no player file, which is what the kill tests are about):
 * <ul>
 * <li>{@code museumgive}: one line that reads the caller's inventory section by section (worn armour, utility, hotbar,
 *     storage, backpack: every museum exhibit found, with its count) against the town record (how many exhibits it
 *     shows and which of the caller's items are on show), plus the save counters of MuseumSaves. Read before a kill
 *     and again after the restart and rejoin.</li>
 * <li>{@code museumgivekit}: wears {@code Armor_Wood_Head}, puts {@code Weapon_Spear_Crude} in the hotbar and a second
 *     copy of each in storage (the D1 proof's starting state).</li>
 * <li>{@code museumgivedesk}: runs the Prep Desk's own handler ({@code MuseumDonations.useCrate} with the caller as a
 *     {@code PlayerDonor}, exactly what the Desk block does) and then prints the museumgive line.</li>
 * </ul>
 */
public final class MuseumGiveCheck {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final String PREFIX = "Museum give state: ";
    static final String KIT = "Museum give kit: ";
    static final String DESK = "Museum give desk: ";
    static final String WORN = "Armor_Wood_Head";
    static final String HOTBAR_TOOL = "Weapon_Spear_Crude";

    private MuseumGiveCheck() {}

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new State());
        AetherhavenTestCommand.addFeatureCheck(new Kit());
        AetherhavenTestCommand.addFeatureCheck(new Desk());
        AetherhavenTestCommand.addFeatureCheck(new Wanted());
    }

    static final String WANTED = "Museum wanted check: ";

    /**
     * Review of m2-fix-give (hunt3 extras 2, D5): the week's Wanted pick never moves within a week, whatever is taken
     * back or placed again, and its bounty is claimed once. Console. A fixture museum (no town, no interior) on the
     * home world thread, with the real catalog, plan and pick; each step applies exactly the record changes the real
     * paths make: a take-back ({@code MuseumTakeBack.removeRecord}: the donation removed, the bonus marked spent) and a
     * placing ({@code MuseumPolicy.record} with today's day, then {@code MuseumWanted.claim} as {@code record} calls it).
     * Way B: the piece that would win this week's draw is on show since an earlier week, so the pick is another piece;
     * taking that old piece back and placing it again must not make it the pick (before the review it did, and the
     * Ledger's Wanted line vanished). Way A: the claimed pick taken back stays the pick and pays no second claim.
     */
    static final class Wanted extends AbstractAsyncCommand {
        Wanted() {
            super("museumwanted", "Museum give: the week's Wanted pick does not move after a take-back or a placing again (D5)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            World home = com.hypixel.hytale.server.core.universe.Universe.get().getDefaultWorld();
            if (home == null) {
                report.accept(WANTED + "FAIL at setup: no default world.");
                return CompletableFuture.completedFuture(null);
            }
            return CompletableFuture.supplyAsync(() -> wantedLine(home), home).orTimeout(30, TimeUnit.SECONDS).handle((line, error) -> {
                Throwable cause = error instanceof java.util.concurrent.CompletionException && error.getCause() != null ? error.getCause() : error;
                report.accept(cause == null ? WANTED + line : WANTED + "FAIL at " + cause.getMessage());
                return null;
            });
        }
    }

    private static void need(boolean ok, String what) {
        if (!ok) {
            throw new IllegalStateException(what);
        }
    }

    /** Home thread. See {@link Wanted}. */
    static String wantedLine(World home) {
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        need(!plan.isEmpty(), "setup: this server has no generated plan");
        long day = com.hexvane.aetherhaven.reputation.VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore());
        UUID townId = UUID.randomUUID();
        TownMuseum museum = new TownMuseum();
        String donorUuid = UUID.randomUUID().toString();
        // X: the piece that would win this week's draw in an empty museum. On show since last week, it is not in the pool.
        String x = MuseumWanted.pick(townId, museum, day);
        need(x != null, "setup: the pool is empty");
        MuseumWing wingX = MuseumCatalog.current().wing(x.substring(0, x.indexOf(':')));
        String itemX = x.substring(x.indexOf(':') + 1);
        String stackX = MuseumStacks.encode(new ItemStack(itemX, 1));
        need(MuseumPolicy.record(museum, wingX, itemX, "WantedCheck", donorUuid, day - MuseumWanted.WEEK_DAYS, stackX), "setup: " + x + " could not be put on show last week");
        String a = MuseumWanted.pick(townId, museum, day);
        need(a != null && !a.equals(x), "setup: with " + x + " on show since last week the pick is " + a);
        need(a.equals(MuseumWanted.wanted(townId, museum, day)), "setup: the Ledger names " + MuseumWanted.wanted(townId, museum, day) + ", not " + a);
        // Way B: X taken back (what removeRecord does), then placed again today (what record does).
        museum.wing(wingX.id()).donated().remove(itemX);
        museum.markWantedPaid(x);
        need(a.equals(MuseumWanted.pick(townId, museum, day)), "way B: after taking back " + x + " the pick is " + MuseumWanted.pick(townId, museum, day) + ", not " + a);
        need(MuseumPolicy.record(museum, wingX, itemX, "WantedCheck", donorUuid, day, stackX), "way B: " + x + " could not be placed again");
        need(!MuseumWanted.claim(townId, museum, wingX.id(), itemX, day), "way B: placing " + x + " again claimed a bounty");
        String afterB = MuseumWanted.pick(townId, museum, day);
        need(a.equals(afterB), "way B: after placing " + x + " again the pick moved from " + a + " to " + afterB);
        need(a.equals(MuseumWanted.wanted(townId, museum, day)), "way B: the Ledger names " + MuseumWanted.wanted(townId, museum, day) + ", not " + a);
        // The real pick A placed: claimed once (a second member's claim is refused), the Ledger line rests.
        MuseumWing wingA = MuseumCatalog.current().wing(a.substring(0, a.indexOf(':')));
        String itemA = a.substring(a.indexOf(':') + 1);
        String stackA = MuseumStacks.encode(new ItemStack(itemA, 1));
        need(MuseumPolicy.record(museum, wingA, itemA, "WantedCheck", donorUuid, day, stackA), "place A: " + a + " could not be placed");
        need(MuseumWanted.claim(townId, museum, wingA.id(), itemA, day), "place A: the placing of " + a + " claimed no bounty");
        need(!MuseumWanted.claim(townId, museum, wingA.id(), itemA, day), "place A: a second claim of " + a + " was paid");
        need(MuseumWanted.wanted(townId, museum, day) == null, "place A: the Ledger still names " + MuseumWanted.wanted(townId, museum, day));
        // Way A: A taken back; the pick stays A (no chain to a second piece), A placed again claims nothing.
        museum.wing(wingA.id()).donated().remove(itemA);
        museum.markWantedPaid(a);
        String afterA = MuseumWanted.pick(townId, museum, day);
        need(a.equals(afterA), "way A: after taking back " + a + " the pick moved to " + afterA);
        need(MuseumWanted.wanted(townId, museum, day) == null, "way A: the Ledger names " + MuseumWanted.wanted(townId, museum, day) + " after the take-back");
        need(MuseumPolicy.record(museum, wingA, itemA, "WantedCheck", donorUuid, day, stackA), "way A: " + a + " could not be placed again");
        need(!MuseumWanted.claim(townId, museum, wingA.id(), itemA, day), "way A: placing " + a + " again claimed a second bounty");
        // The claim survives a save and load of the record (Gson, as towns.json).
        TownMuseum loaded = museum.snapshot();
        need(a.equals(MuseumWanted.pick(townId, loaded, day)), "save: the reloaded record's pick is " + MuseumWanted.pick(townId, loaded, day));
        // Next week a new pick, and neither spent piece can be it.
        String next = MuseumWanted.pick(townId, museum, day + MuseumWanted.WEEK_DAYS);
        need(next == null || (!next.equals(a) && !next.equals(x)), "next week: the pick is the spent piece " + next);
        return "PASS. Home day " + day + ": " + x + " on show since last week, pick " + a + "; " + x + " taken back and placed again: pick "
            + afterB + ", no claim; " + a + " placed: one claim, a second refused; " + a + " taken back: pick " + afterA
            + ", Ledger empty, placed again: no claim; reloaded pick " + a + "; next week " + next + ".";
    }

    private static Consumer<String> reporter(CommandContext ctx) {
        return said -> {
            String text = MuseumInteriorService.checkLine(said);
            ctx.sendMessage(Message.raw(text));
            LOG.atInfo().log(text);
        };
    }

    private record Who(UUID townId, World home) {}

    /** Player world thread. The town of the galleries the player stands in, else the player's active town. */
    private static Who who(World world, Ref<EntityStore> player) {
        if (MuseumInteriorService.isInterior(world)) {
            UUID townId = MuseumInteriorService.townIdOf(world);
            World home = townId == null ? null : MuseumInteriorService.homeOf(townId);
            if (home == null) {
                throw new IllegalStateException("the town of this interior is in no loaded world");
            }
            return new Who(townId, home);
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = TownPlayerResolution.resolveActiveTown(world, world.getEntityStore().getStore(), player, tm);
        if (town == null) {
            throw new IllegalStateException("the caller has no town here");
        }
        return new Who(town.getTownId(), world);
    }

    /** Player world thread. Every museum exhibit item in each inventory section, with its count. */
    private static Map<String, Map<String, Integer>> sections(Store<EntityStore> store, Ref<EntityStore> player) {
        Set<String> exhibits = new java.util.HashSet<>();
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
                exhibits.add(exhibit.itemId());
            }
        }
        Map<String, Map<String, Integer>> out = new LinkedHashMap<>();
        Map<String, ComponentType<EntityStore, ? extends InventoryComponent>> parts = new LinkedHashMap<>();
        parts.put("armour", InventoryComponent.Armor.getComponentType());
        parts.put("utility", InventoryComponent.Utility.getComponentType());
        parts.put("hotbar", InventoryComponent.Hotbar.getComponentType());
        parts.put("storage", InventoryComponent.Storage.getComponentType());
        parts.put("backpack", InventoryComponent.Backpack.getComponentType());
        for (Map.Entry<String, ComponentType<EntityStore, ? extends InventoryComponent>> part : parts.entrySet()) {
            Map<String, Integer> found = new java.util.TreeMap<>();
            ItemContainer container;
            try {
                container = InventoryComponent.getCombined(store, player, part.getValue());
            } catch (RuntimeException none) {
                container = null;
            }
            if (container != null) {
                for (short slot = 0; slot < container.getCapacity(); slot++) {
                    ItemStack stack = container.getItemStack(slot);
                    if (!ItemStack.isEmpty(stack) && exhibits.contains(stack.getItemId())) {
                        found.merge(stack.getItemId(), stack.getQuantity(), Integer::sum);
                    }
                }
            }
            out.put(part.getKey(), found);
        }
        return out;
    }

    /** The museumgive line for the caller: sections against the record. */
    private static CompletableFuture<String> stateLine(World world, Ref<EntityStore> player) {
        return CompletableFuture.supplyAsync(() -> {
            if (!player.isValid()) {
                throw new IllegalStateException("the caller left");
            }
            Who who = who(world, player);
            PlayerRef playerRef = player.getStore().getComponent(player, PlayerRef.getComponentType());
            return new Object[] {who, sections(world.getEntityStore().getStore(), player), playerRef == null ? "?" : playerRef.getUsername()};
        }, world).thenCompose(parts -> {
            Who who = (Who) parts[0];
            @SuppressWarnings("unchecked")
            Map<String, Map<String, Integer>> sections = (Map<String, Map<String, Integer>>) parts[1];
            return MuseumInteriorService.shownKeys(who.home(), who.townId()).thenApply(shown -> {
                Set<String> carriedOnShow = new TreeSet<>();
                for (Map<String, Integer> section : sections.values()) {
                    for (String itemId : section.keySet()) {
                        for (String key : shown) {
                            if (key.endsWith(":" + itemId)) {
                                carriedOnShow.add(key);
                            }
                        }
                    }
                }
                return parts[2] + " in " + world.getName() + ", town " + who.townId() + ". Inventory (museum exhibits only): " + sections
                    + ". The town record shows " + shown.size() + " exhibits: " + new TreeSet<>(shown)
                    + ". Of the items carried, on show too: " + carriedOnShow + ". Saves this run: player files asked "
                    + MuseumSaves.PLAYER_ASKED.get() + ", written " + MuseumSaves.PLAYER_WRITTEN.get() + ", town saves asked " + MuseumSaves.TOWN_ASKED.get() + ".";
            });
        });
    }

    static final class State extends AbstractAsyncCommand {
        State() {
            super("museumgive", "Museum give: the caller's inventory by section against the town record (kill tests)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            if (player == null || !player.isValid()) {
                report.accept(PREFIX + "FAIL at setup: type this as a player.");
                return CompletableFuture.completedFuture(null);
            }
            World world = player.getStore().getExternalData().getWorld();
            return stateLine(world, player).orTimeout(30, TimeUnit.SECONDS).handle((line, error) -> {
                report.accept(error == null ? PREFIX + line : PREFIX + "FAIL at " + error);
                return null;
            });
        }
    }

    static final class Kit extends AbstractAsyncCommand {
        Kit() {
            super("museumgivekit", "Museum give: wear a catalogued helm, hold a catalogued weapon, a second copy of each in storage");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            if (player == null || !player.isValid()) {
                report.accept(KIT + "FAIL at setup: type this as a player.");
                return CompletableFuture.completedFuture(null);
            }
            World world = player.getStore().getExternalData().getWorld();
            return CompletableFuture.supplyAsync(() -> {
                Store<EntityStore> store = world.getEntityStore().getStore();
                List<String> done = new ArrayList<>();
                ItemContainer armour = InventoryComponent.getCombined(store, player, InventoryComponent.Armor.getComponentType());
                ItemContainer hotbar = InventoryComponent.getCombined(store, player, InventoryComponent.Hotbar.getComponentType());
                ItemContainer storage = InventoryComponent.getCombined(store, player, InventoryComponent.Storage.getComponentType());
                done.add("worn " + WORN + " " + armour.addItemStack(new ItemStack(WORN, 1)).succeeded());
                done.add("hotbar " + HOTBAR_TOOL + " " + hotbar.addItemStack(new ItemStack(HOTBAR_TOOL, 1)).succeeded());
                done.add("storage " + WORN + " " + storage.addItemStack(new ItemStack(WORN, 1)).succeeded());
                done.add("storage " + HOTBAR_TOOL + " " + storage.addItemStack(new ItemStack(HOTBAR_TOOL, 1)).succeeded());
                return String.join(", ", done);
            }, world).thenCompose(kit -> stateLine(world, player).thenApply(line -> kit + ". " + line))
                .orTimeout(30, TimeUnit.SECONDS).handle((line, error) -> {
                    report.accept(error == null ? KIT + line : KIT + "FAIL at " + error);
                    return null;
                });
        }
    }

    static final class Desk extends AbstractAsyncCommand {
        Desk() {
            super("museumgivedesk", "Museum give: the Prep Desk's own handler for the caller, then the inventory against the record");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            Consumer<String> report = reporter(ctx);
            Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
            if (player == null || !player.isValid()) {
                report.accept(DESK + "FAIL at setup: type this as a player.");
                return CompletableFuture.completedFuture(null);
            }
            World world = player.getStore().getExternalData().getWorld();
            if (!MuseumInteriorService.isInterior(world)) {
                report.accept(DESK + "FAIL at setup: stand inside the galleries.");
                return CompletableFuture.completedFuture(null);
            }
            @SuppressWarnings("unchecked")
            Map<String, Map<String, Integer>>[] before = new Map[1];
            return CompletableFuture.supplyAsync(() -> {
                PlayerRef playerRef = player.getStore().getComponent(player, PlayerRef.getComponentType());
                if (playerRef == null) {
                    throw new IllegalStateException("the caller is no player");
                }
                before[0] = sections(world.getEntityStore().getStore(), player);
                // The Desk block's Use is MuseumBlockUse.Crate.use -> crate(world, player) -> useCrate with this donor.
                return MuseumDonations.useCrate(world, new MuseumDonations.PlayerDonor(player, playerRef));
            }, world).thenCompose(f -> f)
                .thenCompose(result -> CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(1500, TimeUnit.MILLISECONDS))
                    .thenCompose(ignored -> CompletableFuture.supplyAsync(() -> sections(world.getEntityStore().getStore(), player), world))
                    .thenCompose(after -> stateLine(world, player).thenApply(line -> {
                        // D1 judged: worn armour, utility and hotbar exactly as before; every piece the Desk placed left
                        // storage or backpack (one fewer there).
                        List<String> wrong = new ArrayList<>();
                        for (String part : List.of("armour", "utility", "hotbar")) {
                            if (!before[0].get(part).equals(after.get(part))) {
                                wrong.add(part + " changed from " + before[0].get(part) + " to " + after.get(part));
                            }
                        }
                        for (String key : result.donated()) {
                            String itemId = key.contains(":") ? key.substring(key.indexOf(':') + 1) : key;
                            int was = before[0].get("storage").getOrDefault(itemId, 0) + before[0].get("backpack").getOrDefault(itemId, 0);
                            int now = after.get("storage").getOrDefault(itemId, 0) + after.get("backpack").getOrDefault(itemId, 0);
                            if (now != was - 1) {
                                wrong.add(itemId + " in storage and backpack " + was + " -> " + now);
                            }
                        }
                        String verdict = wrong.isEmpty() && result.kind() == MuseumDonations.Kind.DONATED ? "PASS. " : "FAIL " + wrong + ". ";
                        return verdict + "The Desk did " + result.kind() + " " + result.donated() + "; armour, utility and hotbar before "
                            + before[0].get("armour") + " " + before[0].get("utility") + " " + before[0].get("hotbar") + ". " + line;
                    })))
                .orTimeout(40, TimeUnit.SECONDS).handle((line, error) -> {
                    report.accept(error == null ? DESK + line : DESK + "FAIL at " + error);
                    return null;
                });
        }
    }
}
