package com.hexvane.aetherhaven.stables;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hexvane.aetherhaven.production.BarnPenCompatibility;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.joml.Vector3i;

/**
 * {@code /ah test stables}: checks that the Stables building, the Stablemaster and the horse role loaded on this
 * server, and runs the sale rules on a scratch record. For every built Stables in a loaded world it also checks the
 * authored horse spot has the sale's clear space and that Wren can walk from it to her work spot. It changes no town,
 * spends no gold and spawns nothing.
 */
public final class StablesCheckCommand extends AbstractAsyncCommand {
    public StablesCheckCommand() {
        super("stables", "Check the Stables building, the Stablemaster and the horse sale rules");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String rules;
        try {
            rules = run();
        } catch (IllegalStateException failed) {
            return report(ctx, "Stables check: FAIL at " + failed.getMessage());
        } catch (RuntimeException broken) {
            return report(ctx, "Stables check: FAIL at run: " + broken);
        }
        // Every built Stables in a loaded world: the horse spot is clear and Wren can walk from it to her work spot.
        List<CompletableFuture<String>> built = new ArrayList<>();
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        for (World world : Universe.get().getWorlds().values()) {
            CompletableFuture<String> done = new CompletableFuture<>();
            world.execute(() -> {
                try {
                    done.complete(builtStables(world, plugin));
                } catch (IllegalStateException failed) {
                    done.complete("FAIL at " + failed.getMessage());
                } catch (RuntimeException broken) {
                    done.complete("FAIL at " + world.getName() + ": " + broken);
                }
            });
            built.add(done.completeOnTimeout("FAIL at " + world.getName() + ": the world thread did not answer", 20, TimeUnit.SECONDS));
        }
        return CompletableFuture.allOf(built.toArray(CompletableFuture[]::new)).thenCompose(ignored -> {
            List<String> lines = built.stream().map(CompletableFuture::join).filter(line -> !line.isEmpty()).toList();
            boolean failed = lines.stream().anyMatch(line -> line.startsWith("FAIL"));
            String text = "Stables check: " + (failed ? "FAIL" : "PASS") + ". " + rules
                + (lines.isEmpty() ? " No built Stables in a loaded world." : " " + String.join(" ", lines));
            return report(ctx, text);
        });
    }

    private static CompletableFuture<Void> report(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw(text));
        HytaleLogger.forEnclosingClass().atInfo().log(text);
        return CompletableFuture.completedFuture(null);
    }

    /** On the world thread: each complete Stables of each town in this world. Empty when there is none. */
    private static String builtStables(World world, AetherhavenPlugin plugin) {
        TownManager towns = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        StringBuilder out = new StringBuilder();
        for (TownRecord town : towns.allTowns()) {
            PlotInstance plot = town.findCompletePlotWithConstruction(plugin.getConstructionCatalog(), StablesPolicy.CONSTRUCTION_ID);
            if (plot == null) continue;
            var def = plugin.getConstructionCatalog().get(plot.getConstructionId());
            StablesPaddock.Spot spot = StablesPaddock.spot(def);
            Vector3i cell = StablesPaddock.worldCell(spot, plot);
            String where = "Stables in " + world.getName() + " with its horse spot at " + cell(cell);
            require(cell != null && def != null, where, "the plot has no stored placement");
            require(spot.authored(), where, "the building does not author its horse spot");
            var space = BarnPenCompatibility.space(world, plot, cell);
            require(space == BarnPenCompatibility.Space.CLEAR, where, "the horse spot is " + space + ", a horse would be handed over beside Wren");
            var work = def.getPois().stream().filter(p -> p.getTags().contains("WORK")).findFirst().orElse(null);
            require(work != null, where, "no work spot");
            Vector3i desk = plot.getStoredPrefabWorldAnchor().add(
                PrefabLocalOffset.rotate(plot.resolvePrefabYaw(), work.getLocalX(), work.getLocalY(), work.getLocalZ()));
            int steps = walk(world, plot, cell, desk);
            require(steps >= 0, where, "Wren's work spot " + cell(desk) + " cannot be walked to from the paddock");
            out.append(where).append(": horse spot clear (3x3, 4 high), facing ").append((int) spot.yawDegrees())
                .append(" degrees; Wren's work spot ").append(cell(desk)).append(" is ").append(steps).append(" steps from it on foot.");
        }
        return out.toString();
    }

    /** Steps on the ground floor from one standing cell to another inside the plot, through doors and gates; -1 if none. */
    private static int walk(World world, PlotInstance plot, Vector3i from, Vector3i to) {
        if (from.y != to.y) return -1;
        var seen = new HashMap<Long, Integer>();
        var queue = new ArrayDeque<Vector3i>();
        queue.add(from);
        seen.put(key(from), 0);
        while (!queue.isEmpty()) {
            Vector3i at = queue.poll();
            int d = seen.get(key(at));
            if (at.x == to.x && at.z == to.z) return d;
            for (int[] step : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                Vector3i next = new Vector3i(at.x + step[0], at.y, at.z + step[1]);
                if (seen.containsKey(key(next)) || !plot.containsWorldBlock(next.x, next.y, next.z)) continue;
                if (!VillagerBlockUtil.isNpcStandColumn(world, next.x, next.y, next.z)) continue;
                seen.put(key(next), d + 1);
                queue.add(next);
            }
        }
        return -1;
    }

    private static String cell(Vector3i v) {
        return v == null ? "nowhere" : v.x + ", " + v.y + ", " + v.z;
    }

    private static long key(Vector3i v) {
        return ((long) v.x & 0x1FFFFFL) | (((long) v.z & 0x1FFFFFL) << 21) | (((long) v.y & 0x3FFL) << 42);
    }

    private static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }

    private static String run() {
        require(StablesService.available(), "feature", "the Stables pack is not loaded");
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        require(plugin != null, "plugin", "Aetherhaven is not running");
        var building = plugin.getConstructionCatalog().get(StablesPolicy.CONSTRUCTION_ID);
        require(building != null, "building", StablesPolicy.CONSTRUCTION_ID + " is not in the construction catalog");
        require(NPCPlugin.get().getIndex("Aetherhaven_Stablemaster") >= 0, "villager", "role Aetherhaven_Stablemaster did not load");
        var horse = com.hexvane.aetherhaven.stables.mount.MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
        require(horse != null, "mount", "mount type " + StablesPolicy.MOUNT_TYPE + " did not load");
        require(NPCPlugin.get().getIndex(horse.role()) >= 0, "horse", "role " + horse.role() + " did not load");
        require(com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(horse.whistleItem()) != null,
            "whistle", "item " + horse.whistleItem() + " did not load");
        require(horse.priceGold() > 0 && horse.priceGold() % 5 == 0, "price", "not a multiple of five");
        require(StablesPolicy.check(true, false, true, true) == StablesPolicy.Refusal.NONE, "rules", "a first horse was refused");
        require(StablesPolicy.check(true, true, true, true) == StablesPolicy.Refusal.HERD_FULL, "rules", "a horse past the limit was sold");
        require(
            StablesPolicy.check(true, false, false, true) == StablesPolicy.Refusal.PADDOCK_NOT_LOADED,
            "rules", "a sale went ahead with the paddock unloaded");
        return "plot_stables, the Stablemaster, " + horse.role() + " and " + horse.whistleItem() + " loaded; a horse costs "
            + horse.priceGold() + " gold, one per rider.";
    }
}
