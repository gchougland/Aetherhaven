package com.hexvane.aetherhaven.projects;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** {@code /ah projects}: opens your town's projects page from anywhere. */
final class TownProjectsCommand extends AbstractPlayerCommand {
    TownProjectsCommand() {
        super("projects", "aetherhaven_projects.commands.projects.desc");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef playerRef, World world) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.TOWN_PROJECTS)) {
            ctx.sendMessage(Message.translation("aetherhaven_projects.commands.projects.off"));
            return;
        }
        var tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = TownPlayerResolution.resolveActiveTown(world, store, ref, tm);
        if (town == null || !town.hasMemberOrOwner(playerRef.getUuid())) {
            ctx.sendMessage(Message.translation("aetherhaven_projects.commands.projects.noTown"));
            return;
        }
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) return;
        player.getPageManager().openCustomPage(ref, store, new TownProjectsPage(playerRef, town.getTownId()));
    }
}
