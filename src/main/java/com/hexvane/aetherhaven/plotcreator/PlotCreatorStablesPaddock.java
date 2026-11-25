package com.hexvane.aetherhaven.plotcreator;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.stables.StablesPaddock;
import com.hexvane.aetherhaven.stables.StablesPolicy;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Authoring of the one horse paddock spot every Stables needs: where a bought horse appears. Required for the Stables
 * and every building that counts as one, in Plot Creator and Building Editor alike. The space rule is the sale's own:
 * a three by three of standable floor, four cells clear above, inside the building (see
 * {@code BarnPenCompatibility.space}).
 */
public final class PlotCreatorStablesPaddock {
    private static final String LANG = "aetherhaven_plot_creator.aetherhaven.plotcreator.";

    private PlotCreatorStablesPaddock() {}

    public static boolean required(@Nonnull PlotCreatorDraft draft, @Nullable AetherhavenPlugin plugin) {
        if (draft.isFestivalMode() || draft.isWallMode() || draft.isPropMode() || draft.isDecorationOnly()) {
            return false;
        }
        var ids = new java.util.ArrayList<String>(draft.getCountsAsConstructionIds());
        ids.add(draft.getConstructionId());
        ids.add(draft.getEditingConstructionId());
        for (String id : ids) {
            if (id == null) continue;
            String trimmed = id.trim();
            if (StablesPolicy.CONSTRUCTION_ID.equals(trimmed)) return true;
            if (plugin != null && plugin.getConstructionCatalog().matchesGameplayConstruction(trimmed, StablesPolicy.CONSTRUCTION_ID)) {
                return true;
            }
        }
        return false;
    }

    /** The draft's paddock spot, or null when none is marked. */
    @Nullable
    static PlotCreatorPoiDraft marker(@Nonnull PlotCreatorDraft draft) {
        for (PlotCreatorPoiDraft p : draft.getPois()) {
            if (p.getTags().contains(StablesPaddock.TAG)) return p;
        }
        return null;
    }

    /** The clicked block is the floor; the horse stands in the cell above it, facing where the author looks. */
    static boolean add(
        @Nonnull PlotCreatorSession session,
        @Nonnull Vector3i target,
        @Nonnull PlayerRef player,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store
    ) {
        PlotCreatorDraft draft = session.getDraft();
        Vector3i stand = new Vector3i(target).add(0, 1, 0);
        if (spaceError(session.getWorld(), draft, stand) != null) {
            player.sendMessage(Message.translation(LANG + "error.horsePaddockBlocked"));
            return true;
        }
        HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
        float yaw = head == null ? 0f
            : (float) Math.toDegrees(PlotCreatorSpotPlacement.prefabYawFromWorld(draft, head.getRotation().yaw()));
        boolean moved = place(draft, PlotCreatorLocalCoords.toLocal(draft, stand), yaw);
        player.sendMessage(Message.translation(LANG + (moved ? "hint.horsePaddockMoved" : "hint.horsePaddockMarked")));
        return true;
    }

    /**
     * Records the spot at this prefab-local cell. A Stables has one paddock spot, so an earlier one is replaced.
     *
     * @return true when an earlier spot was replaced
     */
    static boolean place(@Nonnull PlotCreatorDraft draft, @Nonnull int[] local, float yawDegrees) {
        boolean moved = draft.getPois().removeIf(p -> p.getTags().contains(StablesPaddock.TAG));
        PlotCreatorPoiDraft spot = new PlotCreatorPoiDraft();
        spot.setLocal(local[0], local[1], local[2]);
        spot.setTags(List.of(StablesPaddock.TAG));
        spot.setInteractionTargetYawDegrees(yawDegrees);
        draft.getPois().add(spot);
        return moved;
    }

    /** Save barrier without the world (both JSON writers): one spot whose whole three by three lies inside the bounds. */
    @Nullable
    static String validationError(@Nonnull PlotCreatorDraft draft, @Nullable AetherhavenPlugin plugin) {
        if (!required(draft, plugin)) return null;
        long spots = draft.getPois().stream().filter(p -> p.getTags().contains(StablesPaddock.TAG)).count();
        PlotCreatorPoiDraft spot = marker(draft);
        if (spots != 1 || spot == null) return "horsePaddockRequired";
        Vector3i at = PlotCreatorLocalCoords.toWorldBlock(draft, new int[] {spot.getLocalX(), spot.getLocalY(), spot.getLocalZ()});
        for (int x = at.x - 1; x <= at.x + 1; x++) {
            for (int z = at.z - 1; z <= at.z + 1; z++) {
                if (!draft.isInsideBounds(new Vector3i(x, at.y - 1, z)) || !draft.isInsideBounds(new Vector3i(x, at.y + 3, z))) {
                    return "horsePaddockRequired";
                }
            }
        }
        return null;
    }

    /** Save barrier with the world: the marked space must still be clear, as the sale will check it. */
    @Nullable
    static String validateWorld(@Nullable World world, @Nonnull PlotCreatorDraft draft, @Nullable AetherhavenPlugin plugin) {
        if (world == null || !required(draft, plugin)) return null;
        PlotCreatorPoiDraft spot = marker(draft);
        if (spot == null) return "horsePaddockRequired";
        Vector3i at = PlotCreatorLocalCoords.toWorldBlock(draft, new int[] {spot.getLocalX(), spot.getLocalY(), spot.getLocalZ()});
        return spaceError(world, draft, at) == null ? null : "horsePaddockBlocked";
    }

    /** The cells the sale checks around a horse standing at {@code at}. */
    interface Cells {
        boolean inside(int x, int y, int z);
        boolean floor(int x, int y, int z);
        boolean empty(int x, int y, int z);
    }

    @Nullable
    private static String spaceError(@Nullable World world, @Nonnull PlotCreatorDraft draft, @Nonnull Vector3i at) {
        if (world == null) return "horsePaddockBlocked";
        return spaceError(at, new Cells() {
            public boolean inside(int x, int y, int z) { return draft.isInsideBounds(new Vector3i(x, y, z)); }
            public boolean floor(int x, int y, int z) { return VillagerBlockUtil.isNpcStandColumn(world, x, y, z); }
            public boolean empty(int x, int y, int z) { return emptyCell(world, x, y, z); }
        });
    }

    /** Air with no fluid, read without the farm reader's world-thread guard (the creator's click and save paths). */
    private static boolean emptyCell(@Nonnull World world, int x, int y, int z) {
        if (y < ChunkUtil.MIN_Y || ChunkSectionBlockUtil.worldChunkIfTicking(world, x, z) == null) return false;
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (type == null || !BlockType.EMPTY.getId().equals(type.getId())) return false;
        var section = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        var fluids = section == null ? null : world.getChunkStore().getStore().getComponent(section, FluidSection.getComponentType());
        return fluids == null || fluids.getFluidId(x, y, z) == 0;
    }

    /** Same rule as {@code BarnPenCompatibility.space}: 3x3 standable floor, 4 clear cells up, all inside the bounds. */
    @Nullable
    static String spaceError(@Nonnull Vector3i at, @Nonnull Cells cells) {
        for (int x = at.x - 1; x <= at.x + 1; x++) {
            for (int z = at.z - 1; z <= at.z + 1; z++) {
                if (!cells.inside(x, at.y - 1, z) || !cells.inside(x, at.y + 3, z)) return "horsePaddockBlocked";
                if (!cells.floor(x, at.y, z)) return "horsePaddockBlocked";
                for (int y = at.y; y <= at.y + 3; y++) {
                    if (!cells.empty(x, y, z)) return "horsePaddockBlocked";
                }
            }
        }
        return null;
    }
}
