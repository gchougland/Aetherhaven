package com.hexvane.aetherhaven.communitycenter;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.projects.ProjectDefinition;
import com.hexvane.aetherhaven.projects.TownProjectRules;
import com.hexvane.aetherhaven.projects.TownProjects;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Locale;

/**
 * {@code /ah communitycenter <action>} for testing: {@code info}; {@code fill:BUNDLE} (finish a bundle as if given);
 * {@code repair:ROOM} (finish every bundle of a room); {@code reswap:ROOM} (paste the repaired room again);
 * {@code stations} (put every station back now).
 */
final class CommunityCenterCommand extends AbstractPlayerCommand {
    private final RequiredArg<String> action =
        withRequiredArg("action", "info, fill:BUNDLE, repair:ROOM, reswap:ROOM, stations", ArgTypes.STRING);

    CommunityCenterCommand() {
        super("communitycenter", "Inspect or advance your town's Community Center for testing");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef pr, World world) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) return;
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = TownPlayerResolution.resolveActiveTown(world, store, ref, tm);
        if (town == null) {
            ctx.sendMessage(Message.raw("You are not in a town."));
            return;
        }
        CommunityCenterCatalog catalog = CommunityCenterCatalog.get();
        TownProjects state = town.getProjects();
        String raw = ctx.get(action).trim().toLowerCase(Locale.ROOT);
        String arg = raw.contains(":") ? raw.substring(raw.indexOf(':') + 1) : "";
        String verb = raw.contains(":") ? raw.substring(0, raw.indexOf(':')) : raw;
        switch (verb) {
            case "info" -> {
                PlotInstance plot = RoomRepairService.plot(plugin, town);
                StringBuilder sb = new StringBuilder("Community Center: building " + (plot == null ? "not built" : "built")
                    + ", layout " + (catalog.layout() == null ? "missing" : "ok"));
                for (CommunityRoom room : catalog.rooms()) {
                    int done = 0;
                    for (String b : room.bundles()) if (state.isCompleted(b)) done++;
                    sb.append("\n ").append(room.id).append(": ").append(done).append("/").append(room.bundles().size())
                        .append(CommunityCenterRules.isRepaired(state, room) ? " repaired" : "")
                        .append(state.appliedRooms().contains(room.id) ? " applied" : "");
                }
                sb.append("\n ").append(RoomRepairService.stationReport(world, plugin, town));
                ctx.sendMessage(Message.raw(sb.toString()));
            }
            case "fill", "repair" -> {
                java.util.List<ProjectDefinition> bundles = new java.util.ArrayList<>();
                if (verb.equals("fill")) {
                    ProjectDefinition def = catalog.bundle(arg);
                    if (def != null) bundles.add(def);
                } else {
                    CommunityRoom room = catalog.room(arg);
                    if (room != null) bundles.addAll(catalog.bundlesOf(room));
                }
                if (bundles.isEmpty()) {
                    ctx.sendMessage(Message.raw("No such " + (verb.equals("fill") ? "bundle" : "room") + ": " + arg));
                    return;
                }
                for (ProjectDefinition def : bundles) {
                    if (state.isCompleted(def.id)) continue;
                    def.needs().forEach((key, need) -> TownProjectRules.record(state, def, key, pr.getUuid().toString(),
                        TownProjectRules.remaining(state, def, key)));
                    if (TownProjectRules.completeIfReady(state, def)) {
                        CommunityRoom room = catalog.roomOfBundle(def.id);
                        CommunityCenterService.bundleFinished(store, town, room, def);
                        if (CommunityCenterRules.repairIfReady(state, room)) CommunityCenterService.roomRepaired(world, store, tm, town, room);
                    }
                }
                tm.updateTown(town);
                RoomRepairService.applyPending(world, plugin, town.getTownId());
                ctx.sendMessage(Message.raw("Done. " + bundles.size() + " bundle(s) filled."));
            }
            case "reswap" -> {
                if (state.appliedRooms().remove(arg)) tm.updateTown(town);
                RoomRepairService.applyPending(world, plugin, town.getTownId());
                ctx.sendMessage(Message.raw("Restoring " + arg + " again if it is repaired."));
            }
            case "stations" -> {
                RoomRepairService.placeAllStations(world, plugin, town);
                ctx.sendMessage(Message.raw("Stations placed where their chunks are loaded."));
            }
            default -> ctx.sendMessage(Message.raw("Unknown action " + raw));
        }
    }
}
