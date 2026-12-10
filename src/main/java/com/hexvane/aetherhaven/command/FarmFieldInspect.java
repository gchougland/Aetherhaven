package com.hexvane.aetherhaven.command;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.FieldWorkService;
import com.hexvane.aetherhaven.production.FarmFieldJobs;
import com.hexvane.aetherhaven.production.FarmFieldRules;
import com.hexvane.aetherhaven.production.FarmFieldWork;
import com.hexvane.aetherhaven.production.FarmFieldWorld;
import com.hexvane.aetherhaven.production.FarmUpgrades;
import com.hexvane.aetherhaven.production.FarmFields;
import com.hexvane.aetherhaven.production.FarmFieldsState;
import com.hexvane.aetherhaven.production.ProductionEffectiveCatalog;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hexvane.aetherhaven.workplace.FarmerFieldPage;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * Read only: how every finished farm's own field looks to its field screen and to its Farmer in the default world.
 * For a player's save that misbehaves. Changes nothing.
 */
final class FarmFieldInspect extends AbstractAsyncCommand {
    FarmFieldInspect() {
        super("inspect", "Show how each farm's field looks to its screen and its Farmer (read only)");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        World world = Universe.get().getDefaultWorld();
        var plugin = AetherhavenPlugin.get();
        if (world == null || plugin == null) { say(ctx, "No default world."); return CompletableFuture.completedFuture(null); }
        var manager = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        var loads = new ArrayList<CompletableFuture<?>>();
        for (var town : manager.allTowns()) for (var plot : town.getPlotInstances()) {
            if (!FarmFields.isPlot(plot)) continue;
            var f = plot.toFootprint();
            for (int cx = ChunkUtil.chunkCoordinate(f.getMinX()); cx <= ChunkUtil.chunkCoordinate(f.getMaxX()); cx++)
                for (int cz = ChunkUtil.chunkCoordinate(f.getMinZ()); cz <= ChunkUtil.chunkCoordinate(f.getMaxZ()); cz++)
                    for (int s = ChunkUtil.chunkCoordinate(f.getMinY() - 1); s <= ChunkUtil.chunkCoordinate(f.getMaxY() + 1); s++)
                        loads.add(world.getChunkStore().getChunkSectionReferenceAsync(cx, s, cz, GetChunkFlags.SET_TICKING));
            var production = town.peekPlotProduction(plot.getPlotId());
            if (production != null) for (var field : production.farm().fields().values()) {
                if (field.anchor() == null) continue;
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                    for (int s = ChunkUtil.chunkCoordinate(field.anchor().y() - 8); s <= ChunkUtil.chunkCoordinate(field.anchor().y() + 8); s++)
                        loads.add(world.getChunkStore().getChunkSectionReferenceAsync(ChunkUtil.chunkCoordinate(field.anchor().x()) + dx, s,
                            ChunkUtil.chunkCoordinate(field.anchor().z()) + dz, GetChunkFlags.SET_TICKING));
            }
        }
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).thenRunAsync(() -> {
            for (var town : manager.allTowns()) for (var plot : town.getPlotInstances()) {
                if (!FarmFields.isPlot(plot)) continue;
                var production = town.peekPlotProduction(plot.getPlotId());
                var farm = production == null ? null : production.farm();
                var entry = production == null ? null : ProductionEffectiveCatalog.effective(plugin.getProductionCatalog(), plugin.getWorkplaceUnlockCatalog(), FarmFields.CONSTRUCTION, production);
                say(ctx, "Farm " + plot.getPlotId() + " in " + town.getDisplayName() + ": state " + plot.getState() + ", construction " + plot.getConstructionId()
                    + ", footprint " + plot.toFootprint() + ", plan " + (farm == null ? "none" : "adopted " + farm.adopted() + " revision " + farm.revision() + " planned " + farm.plannedCount())
                    + ", catalog " + (entry == null ? "none" : entry.catalogSize()) + ", growable " + (entry == null ? "[]" : FarmFields.growable(town, entry))
                    + ", wheat " + FarmFields.cropIssue(town, entry, "Plant_Crop_Wheat_Item") + ", Farmer doing " + FieldWorkService.doing(plot.getPlotId()));
                if (plot.getState() != PlotInstanceState.COMPLETE) continue;
                var bounds = FarmFields.homeBounds(plot);
                Map<String, Integer> grounds = new TreeMap<>(), crops = new TreeMap<>(), stands = new TreeMap<>();
                for (int x = bounds.minX(); x <= bounds.maxX(); x++) for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    var spot = FarmFieldWorld.inspect(world, town, plot, true, null, bounds, x, z);
                    grounds.merge(spot.ground().name(), 1, Integer::sum);
                    if (spot.crop() != null) {
                        var cell = new com.hexvane.aetherhaven.warehouse.WarehouseBatch.Point(x, spot.y(), z);
                        var type = ChunkSectionBlockUtil.blockType(world, x, spot.y(), z);
                        var planned = farm == null ? null : farm.cell(FarmFieldsState.HOME, x, z);
                        crops.merge(spot.crop().output() + " as " + (type == null ? "?" : type.getId()) + " growth "
                            + String.format(java.util.Locale.ROOT, "%.2f", FarmFieldWorld.growth(world, cell, spot.crop()))
                            + " ripe " + FarmFieldWorld.ripe(world, cell, spot.crop()) + " planned " + (planned == null ? null : planned.crop())
                            + (planned == null ? "" : " view " + FarmFieldWorld.view(world, town, planned)), 1, Integer::sum);
                    }
                    if (spot.ground() == FarmFieldWorld.Ground.BLOCKED || spot.ground() == FarmFieldWorld.Ground.NOT_SOIL)
                        for (int y = bounds.minY(); y <= bounds.maxY(); y++) {
                            var type = ChunkSectionBlockUtil.blockType(world, x, y, z);
                            if (type != null && !"Empty".equals(type.getId())) stands.merge(y + ":" + type.getId(), 1, Integer::sum);
                        }
                }
                say(ctx, "  field " + bounds + ": ground " + grounds + ", crops " + crops);
                if (!stands.isEmpty()) say(ctx, "  blocks in unusable columns " + stands);
                if (farm == null || entry == null) continue;
                var fields = new StringBuilder();
                for (var claimed : farm.fields().entrySet())
                    fields.append(claimed.getKey() == FarmFieldsState.HOME ? " farm's own" : " Scarecrow " + claimed.getValue().anchor())
                        .append(" planned ").append(farm.planned(claimed.getKey()).size()).append(';');
                say(ctx, "  fields:" + fields + " seed store " + farm.seeds() + ", Life Essence spare " + FarmFieldJobs.spareEssence(town, plot, production)
                    + ", basket " + farm.basket() + ", compost " + farm.compost() + ", wheat stored " + production.getAmount("Plant_Crop_Wheat_Item")
                    + " of " + FarmUpgrades.capacity(production, entry, "Plant_Crop_Wheat_Item"));
                var needs = new FarmFieldWork.Needs(true, FarmFieldRules.get().work().basket(), crop -> FarmFields.cropIssue(town, entry, crop) == null,
                    crop -> FarmFieldJobs.seedReady(town, plot, production, crop), crop -> FarmFieldJobs.harvestWanted(production, entry, crop),
                    FarmUpgrades.compostEnriches(production), cell -> false, cell -> 0);
                FarmFieldWork.Look look = (slot, cell) -> FarmFieldWorld.view(world, town, cell);
                var job = FarmFieldWork.next(farm, look, needs);
                say(ctx, "  on duty she would choose: " + (job == null ? "nothing" : job.action() + " " + job.crop() + (job.cell() == null ? "" : " at " + job.cell().point()))
                    + "; cells: " + FarmFieldWork.explain(farm, look, needs));
                say(ctx, "  her last decision: " + (FieldWorkService.reason(plot.getPlotId()) == null ? "none seen since the server started" : FieldWorkService.reason(plot.getPlotId())));
            }
        }, world);
    }

    /** Opens the field screen of the first finished farm in the player's own town, as its Production Storage does. */
    static final class Open extends AbstractPlayerCommand {
        Open() {
            super("open", "Open the field screen of a farm in your town");
            setPermissionGroups("hytale:WorldEditor");
        }
        @Override protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            var plugin = AetherhavenPlugin.get();
            var manager = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            for (var town : manager.allTowns()) {
                if (!town.hasMemberOrOwner(player.getUuid())) continue;
                for (var plot : town.getPlotInstances()) {
                    if (!FarmFields.isPlot(plot) || plot.getState() != PlotInstanceState.COMPLETE) continue;
                    var p = store.getComponent(ref, Player.getComponentType());
                    if (p == null) return;
                    p.getPageManager().openCustomPage(ref, store, new FarmerFieldPage(player, town.getTownId(), plot.getPlotId(), null));
                    say(ctx, "Opened the field screen of farm " + plot.getPlotId());
                    return;
                }
            }
            say(ctx, "No finished farm in your town.");
        }
    }

    /**
     * Test only, changes the player's own town: puts its first farm in the state a player's farm was reported in.
     * Fill the farm's field with wheat from its screen, stock 56 wheat seeds, clear every bed that is not wheat
     * (only the crops, or with "soil" the farmland too), and set a Scarecrow north of the farm whose field is filled
     * with wheat from its screen as well.
     */
    static final class Stage extends AbstractPlayerCommand {
        private final com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg<String> mode =
            withOptionalArg("mode", "crops (default), soil, or full or soilfull to also fill the stores and compost heap", com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes.STRING);
        Stage() {
            super("stage", "Test only: put your town's farm in a reported state (filled wheat, seeds, cleared beds, a Scarecrow field)");
            setPermissionGroups("hytale:WorldEditor");
        }
        @Override protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world) {
            var plugin = AetherhavenPlugin.get();
            var manager = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            String m = ctx.get(mode) == null ? "" : ctx.get(mode);
            boolean soil = m.startsWith("soil"), full = m.endsWith("full");
            for (var town : manager.allTowns()) {
                if (!town.hasMemberOrOwner(player.getUuid())) continue;
                for (var plot : town.getPlotInstances()) {
                    if (!FarmFields.isPlot(plot) || plot.getState() != PlotInstanceState.COMPLETE) continue;
                    var production = FarmFields.production(town, plot);
                    say(ctx, "Fill: " + plain(FarmerFieldPage.pressForCheck(world, manager, town, plot, "Fill")));
                    var farm = production.farm();
                    farm.addSeeds("Plant_Seeds_Wheat", Math.max(0, 56 - farm.seeds("Plant_Seeds_Wheat")), 64);
                    var bounds = FarmFields.homeBounds(plot); int cleared = 0;
                    for (int x = bounds.minX(); x <= bounds.maxX(); x++) for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                        var spot = FarmFieldWorld.inspect(world, town, plot, true, null, bounds, x, z);
                        if (!spot.ok() || spot.crop() == null || "Plant_Crop_Wheat_Item".equals(spot.crop().output())) continue;
                        ChunkSectionBlockUtil.setBlockByKey(world, x, spot.y(), z, "Empty", 0);
                        if (soil) ChunkSectionBlockUtil.setBlockByKey(world, x, spot.y() - 1, z, "Empty", 0);
                        cleared++;
                    }
                    if (full) {
                        var entry = ProductionEffectiveCatalog.effective(plugin.getProductionCatalog(), plugin.getWorkplaceUnlockCatalog(), FarmFields.CONSTRUCTION, production);
                        long cap = FarmUpgrades.capacity(production, entry, "Plant_Crop_Wheat_Item");
                        production.addAmount("Plant_Crop_Wheat_Item", Math.max(0, cap - production.getAmount("Plant_Crop_Wheat_Item")), cap);
                        farm.fillCompost(FarmFieldRules.get().compost().keep());
                        say(ctx, "Stores hold " + production.getAmount("Plant_Crop_Wheat_Item") + " wheat of " + cap + ", compost " + farm.compost());
                    }
                    say(ctx, "Cleared " + cleared + " beds" + (soil ? " down to the soil" : "") + "; seed store " + farm.seeds());
                    var f = plot.toFootprint(); int sx = (f.getMinX() + f.getMaxX()) / 2, sz = f.getMinZ() - 7, ground = Integer.MIN_VALUE;
                    for (int y = f.getMaxY() + 12; y >= f.getMinY() - 12 && ground == Integer.MIN_VALUE; y--) {
                        var type = ChunkSectionBlockUtil.blockType(world, sx, y, sz);
                        if (type != null && !"Empty".equals(type.getId()) && type.getId().startsWith("Soil")) ground = y;
                    }
                    if (ground == Integer.MIN_VALUE) { say(ctx, "No soil north of the farm for a Scarecrow."); }
                    else {
                        var anchor = new com.hexvane.aetherhaven.warehouse.WarehouseBatch.Point(sx, ground + 1, sz);
                        ChunkSectionBlockUtil.setBlockByKey(world, sx, ground + 1, sz, FarmFields.BLOCK, 0);
                        say(ctx, "Scarecrow at " + anchor + ", Fill: " + plain(FarmerFieldPage.pressForCheck(world, manager, town, plot, anchor, "Fill")));
                    }
                    manager.updateTown(town);
                    return;
                }
            }
            say(ctx, "No finished farm in your town.");
        }
        private static String plain(Message m) {
            return m == null ? "the screen would have closed" : com.hypixel.hytale.server.core.util.MessageUtil.formatMessageToPlainString(m.getFormattedMessage());
        }
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw(text));
        AetherhavenPlugin.get().getLogger().atInfo().log("[FarmFieldInspect] %s", text);
    }
}
