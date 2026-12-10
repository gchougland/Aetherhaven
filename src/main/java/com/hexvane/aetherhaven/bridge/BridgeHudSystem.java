package com.hexvane.aetherhaven.bridge;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import java.util.Map;
import org.joml.Vector3d;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Shows {@link BridgeBuilderHud} while the Bridge Builder is in the player's hand and no page is open, and takes it
 * away otherwise. It only reads the player's session; the plan, its cost and anything in its way are worked out by
 * {@link BridgeBuildService} when an end is marked or the style changes, never here.
 */
final class BridgeHudSystem extends EntityTickingSystem<EntityStore> {
    /** What each player's panel last showed, so it is only sent again when something changed. */
    private static final Map<UUID, String> SHOWN = new ConcurrentHashMap<>();

    @Nonnull
    private final Set<Dependency<EntityStore>> dependencies = RootDependency.firstSet();

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return dependencies;
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Query.and(Player.getComponentType());
    }

    @Override
    public void tick(
        float dt,
        int index,
        @Nonnull ArchetypeChunk<EntityStore> chunk,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        Player player = chunk.getComponent(index, Player.getComponentType());
        Ref<EntityStore> ref = chunk.getReferenceTo(index);
        if (player == null) {
            return;
        }
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) {
            return;
        }
        UUID id = playerRef.getUuid();
        ItemStack hand = InventoryComponent.getItemInHand(commandBuffer, ref);
        boolean holding = hand != null && !hand.isEmpty() && BridgeBuilderInteraction.ITEM_ID.equals(hand.getItemId());
        CustomUIHud existing = player.getHudManager().getCustomHud(BridgeBuilderHud.HUD_KEY);
        BridgeSessions.Session guideSession = BridgeSessions.peek(id);
        if (!holding || player.getPageManager().getCustomPage() != null) {
            if (guideSession != null) {
                BridgeBuildService.hideGuide(playerRef, guideSession);
            }
            if (existing instanceof BridgeBuilderHud shown) {
                shown.preview(playerRef, null);
                player.getHudManager().removeCustomHud(playerRef, BridgeBuilderHud.HUD_KEY);
            }
            SHOWN.remove(id);
            return;
        }
        BridgeSessions.Session session = BridgeSessions.peek(id);
        if (session != null && session.first != null && !store.getExternalData().getWorld().getName().equals(session.worldName)) {
            session.clearEnds();
        }
        if (session != null) {
            TransformComponent at = store.getComponent(ref, TransformComponent.getComponentType());
            if (at != null) {
                BridgeBuildService.drawGuide(playerRef, session, new Vector3d(at.getPosition()));
            }
        }
        boolean free = player.getGameMode() == GameMode.Creative;
        BridgeBuilderHud.View view = view(playerRef, session, free);
        String signature = (session == null ? "-" : session.revision + "/" + session.styleIndex) + "/" + view.endsMarked()
            + "/" + view.building() + "/" + free;
        var styles = com.hexvane.aetherhaven.ui.PlayerUiStyle.available();
        boolean diamond = styles != null && styles.usesDiamond(playerRef);
        BridgeBuilderHud hud;
        if (existing instanceof BridgeBuilderHud shown && shown.isDiamond() == diamond) {
            hud = shown;
            if (Objects.equals(SHOWN.get(id), signature)) {
                return;
            }
        } else {
            if (existing instanceof BridgeBuilderHud previous) {
                previous.preview(playerRef, null);
                player.getHudManager().removeCustomHud(playerRef, BridgeBuilderHud.HUD_KEY);
            }
            hud = new BridgeBuilderHud(playerRef, diamond);
            player.getHudManager().addCustomHud(playerRef, hud);
        }
        SHOWN.put(id, signature);
        hud.preview(playerRef, session == null ? null : session.preview);
        hud.refresh(view);
    }

    @Nonnull
    static BridgeBuilderHud.View view(@Nonnull PlayerRef player, @Nullable BridgeSessions.Session session, boolean free) {
        if (session == null) {
            return new BridgeBuilderHud.View(0, -1, BridgePlan.DECK_WIDTH, BridgeBuilderHud.styleName(player, 0), null, free, null, false);
        }
        int ends = session.first == null ? 0 : session.second == null ? 1 : 2;
        int span = ends == 2 ? session.plannedLength : -1;
        return new BridgeBuilderHud.View(
            ends, span, session.width, BridgeBuilderHud.styleName(player, session.styleIndex), session.plannedCost, free,
            session.plannedBlocker, session.isBuilding()
        );
    }

    static void forgetAll() {
        SHOWN.clear();
    }
}
