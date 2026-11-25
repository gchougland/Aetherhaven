package com.hexvane.aetherhaven.lots;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nonnull;

/**
 * Shows on the sign itself whether its lot is held: the {@code Held} state (a "taken" banner across the board) while
 * someone holds the lot, the plain sign otherwise. The block state is saved with the world, so it survives a restart;
 * a sign whose chunk was not loaded when its lot changed is put right the next time its page opens.
 */
public final class LotSignState {
    private LotSignState() {}

    /** The state name for this holding: {@code Held}, or the plain sign. */
    @Nonnull
    static String stateFor(boolean held) {
        return held ? LotsConstants.LOT_SIGN_HELD_STATE : StateData.NULL_STATE_ID;
    }

    /**
     * Switches the sign at the base cell to match {@code held}. Does nothing when its chunk is not in memory or the cell
     * holds no Lot Sign. Returns true when the sign now shows {@code held}. Runs on the world thread.
     */
    public static boolean sync(@Nonnull World world, int x, int y, int z, boolean held) {
        if (ChunkSectionBlockUtil.worldChunkIfInMemory(world, x, z) == null) {
            return false;
        }
        BlockType current = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (!LotsConstants.isLotSign(current)) {
            return false;
        }
        if (!held && LotsConstants.LOT_SIGN_ITEM_ID.equals(current.getId())) {
            return true;
        }
        String wanted = stateFor(held);
        BlockType target = current.getBlockForState(wanted);
        if (target == null) {
            return false;
        }
        if (target.getId().equals(current.getId())) {
            return true;
        }
        Ref<ChunkStore> sectionRef = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (sectionRef == null) {
            return false;
        }
        // Keeps the rotation; the held model shares the sign's hitbox, so its filler cells stay as they are.
        BlockOperations.setBlockInteractionState(world.getChunkStore(), sectionRef, x, y, z, current, wanted, false);
        BlockType after = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return after != null && target.getId().equals(after.getId());
    }
}
