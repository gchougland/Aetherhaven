package com.hexvane.aetherhaven.projects;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** {@code /ah test projects}: read-only check of the shipped projects, their items, the board and the perk sums. */
final class TownProjectsCheckCommand extends AbstractPlayerCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    TownProjectsCheckCommand() {
        super("projects", "Check town projects: data, items, the project board and perk sums (read-only)");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef playerRef, World world) {
        String result;
        try {
            result = run(store, ref, world);
        } catch (RuntimeException ex) {
            result = "Town Projects check: FAIL at exception: " + ex;
        }
        ctx.sendMessage(Message.raw(result));
        LOG.atInfo().log(result);
    }

    private static String run(Store<EntityStore> store, Ref<EntityStore> ref, World world) {
        var catalog = TownProjectCatalog.get();
        if (catalog.all().size() < 8) return "Town Projects check: FAIL at catalog: " + catalog.all().size() + " projects loaded, expected 8 or more";
        if (Item.getAssetMap().getAsset(TownProjectsBootstrap.BOARD_ITEM_ID) == null) {
            return "Town Projects check: FAIL at board: item " + TownProjectsBootstrap.BOARD_ITEM_ID + " is missing";
        }
        int rows = 0;
        for (ProjectDefinition def : catalog.all()) {
            if (def.iconItemId == null || Item.getAssetMap().getAsset(def.iconItemId) == null) {
                return "Town Projects check: FAIL at icons: " + def.id + " icon " + def.iconItemId + " is not an item";
            }
            for (ProjectDefinition.Requirement r : def.requirements()) {
                String id = r.icon();
                if (id.isBlank() || Item.getAssetMap().getAsset(id) == null) {
                    return "Town Projects check: FAIL at requirements: " + def.id + " row " + r.key() + " shows missing item " + id;
                }
                rows++;
            }
        }
        // The perk sums on a scratch state that never touches a town.
        TownProjects scratch = new TownProjects();
        int food = 0, tithe = 0, speed = 0;
        for (ProjectDefinition def : catalog.all()) {
            for (var need : def.needs().entrySet()) TownProjectRules.record(scratch, def, need.getKey(), "check", need.getValue());
            if (!TownProjectRules.completeIfReady(scratch, def) || TownProjectRules.completeIfReady(scratch, def)) {
                return "Town Projects check: FAIL at completion: " + def.id + " did not complete exactly once";
            }
            switch (def.perk.parsed()) {
                case FOOD -> food += def.perk.amount;
                case TITHE -> tithe += def.perk.amount;
                case PRODUCTION -> speed += def.perk.amount;
                default -> {}
            }
        }
        if (TownPerks.foodBonus(scratch) != Math.min(TownPerks.MAX_FOOD, food)
            || TownPerks.tithePercent(scratch) != Math.min(TownPerks.MAX_TITHE_PERCENT, tithe)
            || TownPerks.productionPercent(scratch) != Math.min(TownPerks.MAX_PRODUCTION_PERCENT, speed)) {
            return "Town Projects check: FAIL at perks: sums do not match the data";
        }
        String townPart = "";
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin != null) {
            TownRecord town = TownPlayerResolution.resolveActiveTown(world, store, ref, AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin));
            if (town != null) {
                TownProjects state = town.peekProjects();
                long done = catalog.all().stream().filter(d -> state != null && state.isCompleted(d.id)).count();
                townPart = " Your town: " + done + " finished, " + TownProjectsPage.perkSummary(state) + ".";
            }
        }
        return "Town Projects check: PASS. " + catalog.all().size() + " projects, " + rows + " item rows, all perks: +" + food
            + " food, +" + tithe + "% tithe, " + speed + "% faster." + townPart;
    }
}
