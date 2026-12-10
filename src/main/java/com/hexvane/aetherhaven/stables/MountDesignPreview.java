package com.hexvane.aetherhaven.stables;

import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.packets.buildertools.BuilderToolPrefabPreview;
import com.hypixel.hytale.protocol.packets.buildertools.ClipboardEntityChange;
import com.hypixel.hytale.protocol.packets.interface_.BlockChange;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Shows a mount in the designer's 3D preview: the client's prefab preview, given a patch of grass and one entity
 * wearing the design's model. The client turns and zooms it with the mouse.
 */
final class MountDesignPreview {
    private static final String GROUND = "Soil_Grass";
    /** Facing the camera; the player turns it with the mouse to see the flank and tack. */
    private static final float YAW = (float) Math.toRadians(180.0);
    private static final int GRASS_TINT = 0x7fb34a;
    private static final int WATER_TINT = 0x3d7bc4;

    private MountDesignPreview() {}

    static void send(@Nonnull PlayerRef player, @Nullable Model model) {
        BuilderToolPrefabPreview packet = new BuilderToolPrefabPreview();
        if (model != null) {
            packet.tilt = 18;
            packet.spinSpeed = 0;
            packet.previewScale = 100;
            packet.biomeTint = GRASS_TINT;
            packet.waterTint = WATER_TINT;
            List<BlockChange> blocks = new ArrayList<>();
            int grass = BlockType.getAssetMap().getIndex(GROUND);
            if (grass >= 0) {
                for (int x = -1; x <= 1; x++) {
                    for (int z = -2; z <= 2; z++) {
                        blocks.add(new BlockChange(x, -1, z, grass, (byte) 0));
                    }
                }
            }
            packet.blocksChange = blocks.toArray(BlockChange[]::new);
            ClipboardEntityChange mount = new ClipboardEntityChange();
            mount.x = 0.5f;
            mount.y = 0f;
            mount.z = 0.5f;
            mount.model = model.toPacket();
            mount.bodyOrientation = new Direction(YAW, 0f, 0f);
            mount.lookOrientation = new Direction(YAW, 0f, 0f);
            mount.scale = 0f;
            packet.entityChanges = new ClipboardEntityChange[] {mount};
        }
        player.getPacketHandler().writeNoCache(packet);
    }

    static void clear(@Nonnull PlayerRef player) {
        send(player, null);
    }
}
