package com.hexvane.aetherhaven.placement.keys;

import com.hexvane.aetherhaven.placement.PlotPlacementSession;
import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

/**
 * Keeps each player's key-driven plot placement in step with what they are doing: shows the window while the staff is
 * in hand, holds the player still in Move and Overhead modes, keeps the overhead camera on, applies key repeats, and
 * gives movement and camera back the moment the session stops being active. Anything that changes the world or the
 * player's movement is queued with {@link CommandBuffer#run}, never done while the store is processing.
 */
public final class PlotPlacementControlSystem extends EntityTickingSystem<EntityStore> {
    /** What each player's window last showed. */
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
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                     @Nonnull CommandBuffer<EntityStore> commandBuffer) {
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
        PlotPlacementSession session = PlotPlacementControls.activeSession(ref, commandBuffer, player, id);
        CustomUIHud existing = player.getHudManager().getCustomHud(PlotPlacementHud.HUD_KEY);
        if (session == null) {
            if (existing instanceof PlotPlacementHud) {
                player.getHudManager().removeCustomHud(playerRef, PlotPlacementHud.HUD_KEY);
            }
            SHOWN.remove(id);
            if (PlotPlacementControls.FROZEN.contains(id) || PlotPlacementControls.CAMERA.contains(id)) {
                commandBuffer.run(s -> {
                    if (ref.isValid()) {
                        PlotPlacementControls.release(ref, s, playerRef);
                    }
                });
            }
            return;
        }

        PlotPlacementSession.ControlMode mode = session.getControlMode();
        if (mode == PlotPlacementSession.ControlMode.WALK) {
            if (PlotPlacementControls.FROZEN.contains(id) || PlotPlacementControls.CAMERA.contains(id)) {
                commandBuffer.run(s -> {
                    if (ref.isValid()) {
                        PlotPlacementControls.letWalk(ref, s, playerRef);
                    }
                });
            }
        } else {
            if (!stillHeld(store, ref, id)) {
                commandBuffer.run(s -> {
                    if (ref.isValid()) {
                        PlotPlacementControls.holdStill(ref, s, playerRef);
                    }
                });
            }
            boolean overhead = mode == PlotPlacementSession.ControlMode.OVERHEAD;
            if (overhead && !PlotPlacementControls.CAMERA.contains(id)) {
                commandBuffer.run(s -> {
                    if (ref.isValid()) {
                        PlotPlacementControls.afterChange(ref, s, session);
                    }
                });
            } else if (!overhead && PlotPlacementControls.CAMERA.remove(id)) {
                commandBuffer.run(s -> com.hexvane.aetherhaven.placement.PlotPlacementCameraUtil.resetToPlayerCamera(playerRef));
            }
        }
        commandBuffer.run(s -> {
            if (ref.isValid()) {
                PlotPlacementControls.applyRepeats(ref, s, id, session);
            }
        });

        PlayerUiStyle styles = PlayerUiStyle.available();
        boolean diamond = styles != null && styles.usesDiamond(playerRef);
        boolean several = PlotPlacementControls.severalBuildings(ref, store);
        String signature = session.getRevision() + "/" + mode + "/" + several + "/" + session.getConstructionId();
        PlotPlacementHud hud;
        if (existing instanceof PlotPlacementHud shown && shown.isDiamond() == diamond) {
            hud = shown;
            if (Objects.equals(SHOWN.get(id), signature)) {
                return;
            }
        } else {
            if (existing != null) {
                player.getHudManager().removeCustomHud(playerRef, PlotPlacementHud.HUD_KEY);
            }
            hud = new PlotPlacementHud(playerRef, diamond);
            player.getHudManager().addCustomHud(playerRef, hud);
        }
        SHOWN.put(id, signature);
        hud.refresh(PlotPlacementHud.View.of(session, PlotPlacementControls.buildingName(session), several));
    }

    /** Whether the player is already held still, so the freeze is only re-sent when something undid it. */
    private static boolean stillHeld(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull UUID id) {
        if (!PlotPlacementControls.FROZEN.contains(id)) {
            return false;
        }
        MovementManager movement = store.getComponent(ref, MovementManager.getComponentType());
        if (movement == null) {
            return true;
        }
        MovementSettings s = movement.getSettings();
        return s.baseSpeed == 0f && s.jumpForce == 0f && s.horizontalFlySpeed == 0f && s.verticalFlySpeed == 0f;
    }

    public static void forget(@Nonnull UUID id) {
        SHOWN.remove(id);
        PlotPlacementControls.forget(id);
    }
}
