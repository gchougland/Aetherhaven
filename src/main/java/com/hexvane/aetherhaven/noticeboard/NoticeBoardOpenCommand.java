package com.hexvane.aetherhaven.noticeboard;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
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
import java.util.UUID;
import javax.annotation.Nonnull;

/** {@code /ah test boardopen}: opens the notice board page for the caller's active town, without the block. */
final class NoticeBoardOpenCommand extends AbstractPlayerCommand {
    NoticeBoardOpenCommand() {
        super("boardopen", "Open the Town Notice Board page for your town, without the block");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(
        @Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUID uuid = playerRef.getUuid();
        Player player = store.getComponent(ref, Player.getComponentType());
        if (plugin == null || uuid == null || player == null) {
            return;
        }
        TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).findTownForPlayerInWorld(uuid);
        if (town == null) {
            context.sendMessage(Message.raw("You are not a member of a town in this world."));
            return;
        }
        player.getPageManager().openCustomPage(ref, store, new NoticeBoardPage(playerRef, town.getTownId()));
    }
}
