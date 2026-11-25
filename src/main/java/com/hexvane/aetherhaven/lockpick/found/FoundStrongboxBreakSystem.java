package com.hexvane.aetherhaven.lockpick.found;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Prying a locked found strongbox loose, or breaking an open one. The block itself decides what drops (the held
 * strongbox of its tier when locked, a couple of planks when open); this system refuses a break the box's rules do not
 * allow (another town's box, a war chest reserved for others, a box someone is picking) and forgets the box once it
 * is really gone.
 */
public final class FoundStrongboxBreakSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    public FoundStrongboxBreakSystem() {
        super(BreakBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }

    @Override
    public void handle(
        int index,
        @Nonnull ArchetypeChunk<EntityStore> chunk,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull BreakBlockEvent event
    ) {
        if (event.isCancelled() || !FoundStrongboxService.isFoundBlock(event.getBlockType())) {
            return;
        }
        World world = store.getExternalData().getWorld();
        Vector3i pos = event.getTargetBlock();
        FoundStrongboxStore boxes = FoundStrongboxService.store(world);
        FoundStrongbox box = boxes == null ? null : boxes.at(pos.x, pos.y, pos.z);
        PlayerRef identity = chunk.getComponent(index, PlayerRef.getComponentType());
        if (box != null && identity != null) {
            FoundStrongboxRules.Refusal refusal = FoundStrongboxService.mayBreak(world, box, identity.getUuid());
            if (refusal != FoundStrongboxRules.Refusal.NONE) {
                event.setCancelled(true);
                String key = switch (refusal) {
                    case NOT_MEMBER -> "pick.notMember";
                    case RESERVED -> "pick.reserved";
                    default -> "pick.busy";
                };
                NotificationUtil.sendNotification(identity.getPacketHandler(), Message.translation(FoundStrongboxService.LANG + key),
                    NotificationStyle.Warning);
                return;
            }
        }
        int x = pos.x;
        int y = pos.y;
        int z = pos.z;
        // Forget it only once the block is really gone: a later system may still cancel this break.
        world.execute(() -> {
            if (!FoundStrongboxService.isFoundBlock(ChunkSectionBlockUtil.blockType(world, x, y, z))) {
                if (box != null && !box.opened) FoundStrongboxService.playAt(world, FoundStrongboxService.PRY_SOUND, x + 0.5, y + 0.5, z + 0.5);
                FoundStrongboxService.broken(world, x, y, z);
            }
        });
    }
}
