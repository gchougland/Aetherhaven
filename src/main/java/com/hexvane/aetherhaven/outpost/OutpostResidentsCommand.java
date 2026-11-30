package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.outpost.OutpostClaimService.Found;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.TownJournalAdminService;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * {@code /ah outpost residents ...}: admin and test commands for outpost residents and production. Each answers to
 * the sender and to the server log, so a test run can read where production stands over time.
 */
final class OutpostResidentsCommand extends AbstractCommandCollection {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String DESC = OutpostClaimService.LANG + "cmd.residents.";

    OutpostResidentsCommand() {
        super("residents", DESC + "desc");
        this.setPermissionGroups("hytale:WorldEditor");
        for (String s : List.of("status", "candidates", "page", "take", "finishrepair", "count", "testwarehouse", "warehouse", "use", "breakcrib")) {
            this.addSubCommand(new Simple(s));
        }
        this.addSubCommand(new WithArg("add", "character"));
        this.addSubCommand(new WithArg("remove", "character"));
        this.addSubCommand(new WithArg("specialty", "specialty"));
        this.addSubCommand(new WithArg("testhouse", "character"));
    }

    private static void say(@Nonnull CommandContext ctx, @Nonnull String text) {
        ctx.sendMessage(Message.raw(text));
        LOG.atInfo().log("[residents] %s", text);
    }

    @Nullable
    private static Found nearest(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        Vector3d p = t == null ? new Vector3d() : t.getPosition();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Found best = null;
        double bestSq = Double.MAX_VALUE;
        for (TownRecord town : tm.allTowns()) {
            List<OutpostRecord> outposts = town.peekOutposts();
            if (outposts == null || !world.getName().equals(town.getWorldName())) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                double dx = o.centreX() - p.x;
                double dz = o.centreZ() - p.z;
                if (dx * dx + dz * dz < bestSq) {
                    bestSq = dx * dx + dz * dz;
                    best = new Found(town, o);
                }
            }
        }
        return best;
    }

    private static void run(
        @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world, @Nonnull String what, @Nullable String arg
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Found found = plugin == null ? null : nearest(world, plugin, store, ref);
        if (plugin == null || found == null) {
            say(ctx, "No outpost in this world.");
            return;
        }
        TownRecord town = found.town();
        OutpostRecord outpost = found.outpost();
        switch (what) {
            case "status" -> say(ctx, "residents status: " + OutpostResidentsService.describe(world, town, outpost));
            case "count" -> {
                OutpostProduction.Step step = OutpostResidentsService.count(world, plugin, town, outpost);
                say(ctx, "residents count: made " + step.made() + " in " + step.workSeconds() + " work seconds, full=" + step.full()
                    + "; " + OutpostResidentsService.describe(world, town, outpost));
            }
            case "candidates" -> {
                for (OutpostResidentsService.Candidate c : OutpostResidentsService.candidates(world, plugin, town, outpost)) {
                    say(ctx, String.format(Locale.ROOT, "  candidate %s (%s) skill=%d posting=%s resident=%s houseQuest=%s refused=%s portrait=%s",
                        c.characterId(), c.name(), c.skill(), c.posting(), c.resident(), c.houseQuest(), c.why(), c.portrait()));
                }
                say(ctx, "residents candidates: beds " + OutpostResidentsService.beds(world, plugin, town, outpost));
            }
            case "page" -> {
                OutpostResidentsPage.open(ref, store, town.getTownId(), outpost.id(), null);
                say(ctx, "residents page: opened for " + playerRef.getUsername());
            }
            case "take" -> say(ctx, "residents take: " + OutpostResidentsService.take(world, plugin, store, ref, playerRef.getUuid(), town, outpost)
                + " goods into " + playerRef.getUsername() + "'s bag; " + OutpostResidentsService.describe(world, town, outpost));
            case "finishrepair" -> {
                // Test only: finishes an assembling repair at once, as the town journal's admin finish does for plots.
                PlotInstance plot = OutpostRepairService.plotOf(town, outpost);
                TownJournalAdminService.FinishPlotResult r = plot == null ? TownJournalAdminService.FinishPlotResult.NOT_ASSEMBLING
                    : TownJournalAdminService.tryFinishAssemblingPlot(world, plugin, town, store, plot.getPlotId());
                say(ctx, "TEST residents finishrepair: " + r + "; plot " + (plot == null ? "none" : plot.getState()));
            }
            case "use" -> {
                // What pressing Use on the crib does, for a test player that cannot aim at a block.
                org.joml.Vector3i cell = OutpostResidentsService.stockpileCell(town, outpost);
                if (cell == null) {
                    say(ctx, "residents use: this outpost has no stockpile cell");
                    return;
                }
                Message answer = UseStockpileInteraction.use(world, plugin, store, ref, playerRef.getUuid(), cell.x, cell.y, cell.z);
                if (answer != null) {
                    ctx.sendMessage(answer);
                }
                say(ctx, "residents use of the stockpile at " + cell.x + "," + cell.y + "," + cell.z + " by " + playerRef.getUsername()
                    + ": " + (answer == null ? "opened the resident page" : "answered " + answer.getMessageId())
                    + "; " + OutpostResidentsService.describe(world, town, outpost));
            }
            case "breakcrib" -> {
                // Test only: empties the crib's cell, as a break would, to see the fort set its crib down again.
                org.joml.Vector3i cell = OutpostResidentsService.stockpileCell(town, outpost);
                if (cell != null) {
                    com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockEmpty(world, cell.x, cell.y, cell.z, 0);
                }
                say(ctx, "TEST residents breakcrib: emptied " + cell + "; " + OutpostResidentsService.describe(world, town, outpost));
            }
            case "testwarehouse" -> {
                // Test only: the town's books get a finished Warehouse (no blocks), as the test town outfitter does,
                // so the dawn carry has somewhere to go on a bare test server.
                if (!town.hasCompletePlotWithConstruction(plugin.getConstructionCatalog(), com.hexvane.aetherhaven.construction.SiteSalvage.WAREHOUSE)) {
                    int x = town.getCharterX() + 12;
                    int y = town.getCharterY();
                    int z = town.getCharterZ();
                    town.addPlotInstance(new PlotInstance(java.util.UUID.randomUUID(), com.hexvane.aetherhaven.construction.SiteSalvage.WAREHOUSE,
                        com.hexvane.aetherhaven.town.PlotInstanceState.COMPLETE,
                        new com.hexvane.aetherhaven.town.PlotFootprintRecord(x, y, z, x + 4, y + 4, z + 4), x, y, z, System.currentTimeMillis()));
                    AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
                }
                say(ctx, "TEST residents testwarehouse: the town's books hold a finished Warehouse");
            }
            case "testhouse" -> {
                // Test only: a finished town house in the books (no blocks) with this townsfolk in its bed, so a bare test
                // server has a member who lives in town and can move to the outpost.
                java.util.UUID entity = OutpostResidentsService.entityOf(world, town, arg == null ? "" : arg);
                if (entity == null) {
                    say(ctx, "TEST residents testhouse: " + arg + " has no entity known to the town");
                    return;
                }
                int x = town.getCharterX() - 12;
                int y = town.getCharterY();
                int z = town.getCharterZ() + town.getPlotInstances().size() * 6;
                PlotInstance house = new PlotInstance(java.util.UUID.randomUUID(), com.hexvane.aetherhaven.AetherhavenConstants.CONSTRUCTION_PLOT_HOUSE,
                    com.hexvane.aetherhaven.town.PlotInstanceState.COMPLETE,
                    new com.hexvane.aetherhaven.town.PlotFootprintRecord(x, y, z, x + 4, y + 4, z + 4), x, y, z, System.currentTimeMillis());
                house.setHomeResidentAt(0, entity);
                town.addPlotInstance(house);
                AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
                say(ctx, "TEST residents testhouse: " + arg + " (" + entity + ") lives in town house " + house.getPlotId());
            }
            case "warehouse" -> {
                var wh = town.getWarehouse();
                StringBuilder line = new StringBuilder("residents warehouse output:");
                for (short i = 0; i < wh.slots(com.hexvane.aetherhaven.warehouse.TownWarehouse.Page.OUTPUT); i++) {
                    var stack = wh.stack(com.hexvane.aetherhaven.warehouse.TownWarehouse.Page.OUTPUT, i);
                    if (stack != null && !com.hypixel.hytale.server.core.inventory.ItemStack.isEmpty(stack)) {
                        line.append(' ').append(stack.getItemId()).append('x').append(stack.getQuantity());
                    }
                }
                say(ctx, line.toString());
            }
            case "add", "remove" -> {
                OutpostResidentsService.Change change =
                    OutpostResidentsService.setResident(world, plugin, town, outpost, arg == null ? "" : arg, "add".equals(what));
                ctx.sendMessage(change.message());
                say(ctx, "residents " + what + " " + arg + ": ok=" + change.ok() + " answer=" + change.message().getMessageId()
                    + " residents now " + OutpostResidentsService.residentKeys(town, outpost));
            }
            case "specialty" -> {
                OutpostResidentsService.Change change =
                    OutpostResidentsService.chooseSpecialty(world, plugin, town, outpost, arg == null ? "" : arg);
                ctx.sendMessage(change.message());
                say(ctx, "residents specialty " + arg + ": ok=" + change.ok() + " answer=" + change.message().getMessageId()
                    + "; " + OutpostResidentsService.describe(world, town, outpost));
            }
            default -> say(ctx, "Unknown.");
        }
    }

    private static final class Simple extends AbstractPlayerCommand {
        private final String what;

        Simple(@Nonnull String what) {
            super(what, DESC + what);
            this.setPermissionGroups("hytale:WorldEditor");
            this.what = what;
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            run(ctx, store, ref, playerRef, world, what, null);
        }
    }

    private static final class WithArg extends AbstractPlayerCommand {
        private final String what;
        private final RequiredArg<String> arg;

        WithArg(@Nonnull String what, @Nonnull String argName) {
            super(what, DESC + what);
            this.setPermissionGroups("hytale:WorldEditor");
            this.what = what;
            this.arg = this.withRequiredArg(argName, DESC + argName + ".arg", ArgTypes.STRING);
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            run(ctx, store, ref, playerRef, world, what, arg.get(ctx));
        }
    }
}
