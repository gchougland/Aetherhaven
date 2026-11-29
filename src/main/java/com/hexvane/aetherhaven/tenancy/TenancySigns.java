package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Keeps each Shop Sign showing its shop: the board state (plain "To Let", Open, Closed, or Behind on rent) and a
 * nameplate under it with the shop's name ("Pip's Shop"). The truth is the lease; the block state and the nameplate
 * are only a picture of it, redrawn on every change and every few game minutes for loaded signs, so a sign in a chunk
 * that was unloaded when its shop changed is right again as soon as it is seen.
 */
public final class TenancySigns {
    /** Nameplate entities by plot id (never saved: they are spawned again whenever a sign is drawn). */
    private static final Map<UUID, UUID> PLATES = new ConcurrentHashMap<>();
    private static final Map<UUID, String> PLATE_TEXT = new ConcurrentHashMap<>();
    private static final float ANCHOR_SCALE = 0.001f;
    /** Why the last nameplate could not be put up, for the in-game check; null when it was. */
    static volatile String lastPlateProblem;

    private TenancySigns() {}

    /** The board state for a lease. */
    @Nonnull
    static String stateFor(@Nullable ShopLease lease, boolean open) {
        if (lease == null || !lease.hasTenant()) {
            return StateData.NULL_STATE_ID;
        }
        if (TenancyRules.isBehind(lease)) {
            return TenancyConstants.SIGN_STATE_BEHIND;
        }
        if (!lease.commercial()) return StateData.NULL_STATE_ID;
        return open ? TenancyConstants.SIGN_STATE_OPEN : TenancyConstants.SIGN_STATE_CLOSED;
    }

    /** Redraws every rentable shop sign of a town whose chunk is in memory. World thread. */
    public static void refresh(@Nonnull AetherhavenPlugin plugin, @Nonnull World world, @Nonnull TownRecord town) {
        for (PlotInstance plot : town.getPlotInstances()) {
            TenancyService.Site site = plot == null ? null : TenancyService.site(plugin, town, plot);
            if (site != null) {
                draw(world, site);
            }
        }
    }

    @Nullable
    static Vector3i position(World world, TenancyService.Site site) {
        if (site.lease().hasPlacedSign()) {
            return TenancyService.worldPos(site.plot(), site.def(), site.lease().placedSignLocal());
        }
        return TenancyService.worldPos(site.plot(), site.def(), site.def().getTenancy().getSignLocalPos());
    }

    static boolean isSignAt(World world, Vector3i at) {
        if (at == null || !ChunkSectionBlockUtil.isChunkInMemory(world, at.x, at.z)) {
            return false;
        }
        var block = ChunkSectionBlockUtil.blockType(world, at.x, at.y, at.z);
        return block != null && TenancyConstants.isSign(block.getId());
    }

    /** Redraws one sign and its nameplate. Returns the sign's world position, or null when it could not be drawn. */
    @Nullable
    public static Vector3i draw(@Nonnull World world, @Nonnull TenancyService.Site site) {
        Vector3i at = position(world, site);
        if (at == null || ChunkSectionBlockUtil.worldChunkIfInMemory(world, at.x, at.z) == null) {
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        boolean open = TenancyService.isOpen(store, site.lease());
        if (!setState(world, at, stateFor(site.lease(), open))) return null;
        plate(world, store, site.plot().getPlotId(), at, TenancyRules.signName(site.lease()));
        return at;
    }

    static boolean setState(@Nonnull World world, @Nonnull Vector3i at, @Nonnull String wanted) {
        BlockType current = ChunkSectionBlockUtil.blockType(world, at.x, at.y, at.z);
        if (current == null || !TenancyConstants.isSign(current.getId())) {
            return false;
        }
        if (StateData.NULL_STATE_ID.equals(wanted) && TenancyConstants.SIGN_ID.equals(current.getId())) {
            return true;
        }
        BlockType target = current.getBlockForState(wanted);
        if (target == null || target.getId().equals(current.getId())) {
            return target != null;
        }
        Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, at.x, at.y, at.z);
        if (section == null) {
            return false;
        }
        BlockOperations.setBlockInteractionState(world.getChunkStore(), section, at.x, at.y, at.z, current, wanted, false);
        if (TenancyConstants.SIGN_STATE_OPEN.equals(wanted) || TenancyConstants.SIGN_STATE_CLOSED.equals(wanted)) UiSoundEffects.play3d(world.getEntityStore().getStore(), TenancyConstants.SOUND_SIGN_FLIP, at.x + 0.5, at.y + 0.5, at.z + 0.5);
        return true;
    }

    /** Puts the shop's name under the sign, or takes it away when there is no tenant. */
    private static void plate(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull UUID plotId,
                              @Nonnull Vector3i sign, @Nullable String text) {
        UUID existing = PLATES.get(plotId);
        Ref<EntityStore> ref = existing == null ? null : store.getExternalData().getRefFromUUID(existing);
        boolean alive = ref != null && ref.isValid();
        if (text == null || text.isBlank()) {
            if (alive) {
                store.removeEntity(ref, RemoveReason.REMOVE);
            }
            PLATES.remove(plotId);
            PLATE_TEXT.remove(plotId);
            return;
        }
        if (alive && Objects.equals(text, PLATE_TEXT.get(plotId))) {
            return;
        }
        if (alive) {
            store.removeEntity(ref, RemoveReason.REMOVE);
        }
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(AetherhavenConstants.MODEL_ASSET_BUILDING_MARKER);
        if (asset == null) {
            lastPlateProblem = "no Building_Marker model asset";
            return;
        }
        Model anchor = Model.createScaledModel(asset, ANCHOR_SCALE);
        Holder<EntityStore> holder = store.getRegistry().newHolder();
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(),
            new TransformComponent(new Vector3d(sign.x + 0.5, sign.y - 0.35, sign.z + 0.5), new Rotation3f(0f, 0f, 0f)));
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(anchor));
        holder.putComponent(Nameplate.getComponentType(), new Nameplate(text));
        holder.putComponent(DisplayNameComponent.getComponentType(), new DisplayNameComponent(Message.raw(text)));
        holder.ensureComponent(UUIDComponent.getComponentType());
        Ref<EntityStore> spawned = store.addEntity(holder, AddReason.SPAWN);
        UUIDComponent uc = spawned == null ? null : store.getComponent(spawned, UUIDComponent.getComponentType());
        lastPlateProblem = spawned == null ? "addEntity gave no entity" : uc == null ? "the entity has no uuid" : null;
        if (uc != null) {
            PLATES.put(plotId, uc.getUuid());
            PLATE_TEXT.put(plotId, text);
        }
    }

    /** The nameplate text now shown for a plot, for the self check. */
    @Nullable
    static String plateText(@Nonnull UUID plotId) {
        return PLATE_TEXT.get(plotId);
    }
}
