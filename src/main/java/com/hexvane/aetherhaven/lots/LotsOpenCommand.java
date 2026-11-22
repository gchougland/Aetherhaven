package com.hexvane.aetherhaven.lots;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/**
 * {@code /ah test lotopen}: for testing without placing by hand. Stands a Lot Sign two blocks east of the caller
 * (on an empty cell) and opens its page, exactly as using the sign does.
 */
final class LotsOpenCommand extends AbstractPlayerCommand {
    LotsOpenCommand() {
        super("lotopen", "Place a Lot Sign beside you and open its page");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(
        @Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world
    ) {
        Player player = store.getComponent(ref, Player.getComponentType());
        TransformComponent at = store.getComponent(ref, TransformComponent.getComponentType());
        if (player == null || at == null) {
            return;
        }
        int x = (int) Math.floor(at.getPosition().x) + 2;
        int y = (int) Math.floor(at.getPosition().y);
        int z = (int) Math.floor(at.getPosition().z);
        var here = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (here == null || !LotsConstants.LOT_SIGN_ITEM_ID.equals(here.getId())) {
            if (!ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, LotsConstants.LOT_SIGN_ITEM_ID, 0)) {
                context.sendMessage(Message.raw("Could not place a Lot Sign at " + x + " " + y + " " + z + "."));
                return;
            }
        }
        LotsSignPage page = LotsSignPage.create(ref, playerRef, x, y, z);
        if (page != null) {
            player.getPageManager().openCustomPage(ref, store, page);
        }
    }
}
