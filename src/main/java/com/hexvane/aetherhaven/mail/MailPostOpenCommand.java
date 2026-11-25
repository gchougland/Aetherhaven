package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * {@code /ah test postopen}: opens the Mailbox page by the same code as a Mailbox block, without one, for testing player
 * mail with the headless test player (which cannot use blocks). A player in no town gets the visitor's page.
 */
final class MailPostOpenCommand extends AbstractPlayerCommand {
    MailPostOpenCommand() {
        super("postopen", "Open the mailbox page without a mailbox block, for player mail tests");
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
        player.getPageManager().openCustomPage(ref, store, new MailboxPage(playerRef, town == null ? null : town.getTownId()));
    }
}
