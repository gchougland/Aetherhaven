package com.hexvane.aetherhaven.placement.keys;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.input.AetherhavenInputActions;
import com.hexvane.aetherhaven.input.ToolActionRouter;
import com.hexvane.aetherhaven.placement.PlotPlacementCameraUtil;
import com.hexvane.aetherhaven.placement.PlotPlacementNudgeUtil;
import com.hexvane.aetherhaven.placement.PlotPlacementService;
import com.hexvane.aetherhaven.placement.PlotPlacementSession;
import com.hexvane.aetherhaven.placement.PlotPlacementSessionFactory;
import com.hexvane.aetherhaven.placement.PlotPlacementSessions;
import com.hexvane.aetherhaven.placement.PlotPlacementSnapUtil;
import com.hexvane.aetherhaven.plot.PlotTokenInventory;
import com.hexvane.aetherhaven.plot.PlotTokenPlacementOption;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Plot placement driven by keys: while a staff session is active (the staff in hand, no page open, same world) the
 * Aetherhaven actions move, turn and build the ghost, Move and Overhead modes hold the player still, and the window at
 * the top left shows what each key does. Everything here runs on the world thread.
 */
public final class PlotPlacementControls {
    private static final String OWNER = "plot-placement";

    /** Actions that repeat while held. */
    private static final List<String> REPEATING = List.of(
        AetherhavenInputActions.NUDGE_FORWARD, AetherhavenInputActions.NUDGE_BACK, AetherhavenInputActions.NUDGE_LEFT,
        AetherhavenInputActions.NUDGE_RIGHT, AetherhavenInputActions.RAISE, AetherhavenInputActions.LOWER,
        AetherhavenInputActions.PAN_FORWARD, AetherhavenInputActions.PAN_BACK, AetherhavenInputActions.PAN_LEFT,
        AetherhavenInputActions.PAN_RIGHT, AetherhavenInputActions.ZOOM_IN, AetherhavenInputActions.ZOOM_OUT
    );
    private static final List<String> CAMERA_ONLY = List.of(
        AetherhavenInputActions.PAN_FORWARD, AetherhavenInputActions.PAN_BACK, AetherhavenInputActions.PAN_LEFT,
        AetherhavenInputActions.PAN_RIGHT, AetherhavenInputActions.ZOOM_IN, AetherhavenInputActions.ZOOM_OUT
    );
    private static final List<String> SINGLE = List.of(
        AetherhavenInputActions.ROTATE, AetherhavenInputActions.CONFIRM, AetherhavenInputActions.CANCEL,
        AetherhavenInputActions.TOOL_MODE, AetherhavenInputActions.CAMERA, AetherhavenInputActions.STYLE,
        AetherhavenInputActions.BACK
    );

    /** Blocks applied so far for each held repeating key, per player. */
    private static final Map<UUID, Map<String, Integer>> APPLIED = new ConcurrentHashMap<>();
    /** Players this controller has frozen, so only they are unfrozen. */
    static final Set<UUID> FROZEN = ConcurrentHashMap.newKeySet();
    /** Players whose camera this controller has taken over. */
    static final Set<UUID> CAMERA = ConcurrentHashMap.newKeySet();

    private PlotPlacementControls() {}

    public static void register() {
        for (String action : REPEATING) {
            ToolActionRouter.register(action, ToolActionRouter.SESSION, OWNER, PlotPlacementControls::onRepeating);
        }
        for (String action : SINGLE) {
            ToolActionRouter.register(action, ToolActionRouter.SESSION, OWNER, PlotPlacementControls::onSingle);
        }
    }

    /** Whether the player's keys drive the ghost right now. */
    @Nullable
    static PlotPlacementSession activeSession(@Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> accessor,
                                              @Nonnull Player player, @Nonnull UUID playerId) {
        PlotPlacementSession session = PlotPlacementSessions.get(playerId);
        if (session == null || !session.isKeyControlled() || player.getPageManager().getCustomPage() != null) {
            return null;
        }
        if (!session.getWorld().getName().equals(accessor.getExternalData().getWorld().getName())) {
            return null;
        }
        return holdsStaff(accessor, ref) ? session : null;
    }

    static boolean holdsStaff(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        ItemStack hand = InventoryComponent.getItemInHand(accessor, ref);
        return hand != null && !hand.isEmpty() && AetherhavenConstants.PLOT_PLACEMENT_TOOL_ITEM_ID.equals(hand.getItemId());
    }

    @Nullable
    private static PlotPlacementSession activeSession(@Nonnull ToolActionRouter.Press press) {
        if (!press.ref().isValid()) {
            return null;
        }
        return activeSession(press.ref(), press.store(), press.player(), press.playerRef().getUuid());
    }

    private static boolean onRepeating(@Nonnull ToolActionRouter.Press press) {
        UUID id = press.playerRef().getUuid();
        if (press.ended()) {
            Map<String, Integer> applied = APPLIED.get(id);
            return applied != null && applied.remove(press.actionId()) != null;
        }
        PlotPlacementSession session = activeSession(press);
        if (session == null) {
            return false;
        }
        boolean overhead = session.getControlMode() == PlotPlacementSession.ControlMode.OVERHEAD;
        if (CAMERA_ONLY.contains(press.actionId())) {
            if (!overhead) {
                return false; // pan and zoom only mean something under the overhead camera
            }
        } else {
            boolean nudge = !press.actionId().equals(AetherhavenInputActions.RAISE) && !press.actionId().equals(AetherhavenInputActions.LOWER);
            if (nudge && session.getControlMode() == PlotPlacementSession.ControlMode.WALK) {
                return false; // walking: W, A, S, D are the player's own
            }
        }
        APPLIED.computeIfAbsent(id, k -> new ConcurrentHashMap<>()).put(press.actionId(), 1);
        applyBlocks(press.ref(), press.store(), session, press.actionId(), 1);
        later(press, () -> afterChange(press.ref(), press.store(), session));
        return true;
    }

    private static boolean onSingle(@Nonnull ToolActionRouter.Press press) {
        PlotPlacementSession session = activeSession(press);
        if (session == null) {
            return false;
        }
        if (!press.started()) {
            return true;
        }
        Ref<EntityStore> ref = press.ref();
        Store<EntityStore> store = press.store();
        String action = press.actionId();
        if (!action.equals(AetherhavenInputActions.CONFIRM)) {
            session.setConfirmArmed(false);
        }
        switch (action) {
            case AetherhavenInputActions.ROTATE -> {
                session.setCommitError(null);
                PlotPlacementService.rotate(session);
            }
            case AetherhavenInputActions.TOOL_MODE -> setMode(ref, store, session, PlacementModes.afterModeKey(session.getControlMode()));
            case AetherhavenInputActions.CAMERA -> {
                PlotPlacementSession.ControlMode was = session.getControlMode();
                PlacementModes.CameraStep step = PlacementModes.afterCameraKey(
                    was, session.getOverheadAngle(), session.getModeBeforeOverhead(), PlotPlacementCameraUtil.OVERHEAD_PITCHES.length);
                if (was != PlotPlacementSession.ControlMode.OVERHEAD) {
                    session.setModeBeforeOverhead(was);
                    setMode(ref, store, session, step.mode());
                } else if (step.mode() != PlotPlacementSession.ControlMode.OVERHEAD) {
                    setMode(ref, store, session, step.mode());
                }
                session.setOverheadAngle(step.angle());
            }
            case AetherhavenInputActions.BACK -> {
                if (session.getControlMode() != PlotPlacementSession.ControlMode.WALK) {
                    return false;
                }
                session.setCommitError(null);
                PlotPlacementSnapUtil.snapSessionToPlayer(session, ref, store);
            }
            case AetherhavenInputActions.STYLE -> {
                if (!nextBuilding(ref, store, session)) {
                    return true;
                }
            }
            case AetherhavenInputActions.CANCEL -> {
                later(press, () -> end(ref, store, press.playerRef(), session));
                return true;
            }
            case AetherhavenInputActions.CONFIRM -> {
                later(press, () -> confirm(ref, store, press.playerRef(), session));
                return true;
            }
            default -> {
                return false;
            }
        }
        later(press, () -> afterChange(ref, store, session));
        return true;
    }

    /**
     * Runs world-changing work (preview, build, ending) after the current packet is handled, as the old page did: the
     * preview writes hologram transforms and the build reads chunks, neither of which may happen mid-processing.
     */
    private static void later(@Nonnull ToolActionRouter.Press press, @Nonnull Runnable work) {
        press.store().getExternalData().getWorld().execute(() -> {
            if (press.ref().isValid()) {
                work.run();
            }
        });
    }

    private static void confirm(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef,
                                @Nonnull PlotPlacementSession session) {
        if (ConfirmGate.needsSecondPress(session.isMoveMode(), session.isConfirmArmed())) {
            session.setConfirmArmed(true);
            return;
        }
        session.setConfirmArmed(false);
        String err = PlotPlacementService.tryPlace(ref, store, session);
        if (err == null) {
            end(ref, store, playerRef, session);
        } else {
            session.setCommitError(err.isEmpty() ? null : err);
            session.touch();
        }
    }

    private static void setMode(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session,
                                @Nonnull PlotPlacementSession.ControlMode mode) {
        session.setControlMode(mode);
        session.clearBirdsEyeSnapshot();
        session.resetBirdsEyePan();
        clearHeld(store.getComponent(ref, PlayerRef.getComponentType()));
    }

    /**
     * Style: the next of the plot tokens and move tokens carried, applied the way the old page's building list did
     * (building, the plot being moved, and a rotation facing the player for a new plot).
     */
    private static boolean nextBuilding(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return false;
        }
        CombinedItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        List<PlotTokenPlacementOption> options = PlotTokenInventory.listPlacementOptions(plugin, inv);
        if (options.size() < 2) {
            return false;
        }
        String currentValue = session.isMoveMode() && session.getMovePlotId() != null
            ? PlotTokenPlacementOption.MOVE_VALUE_PREFIX + session.getMovePlotId()
            : session.getConstructionId();
        int current = -1;
        for (int k = 0; k < options.size(); k++) {
            if (options.get(k).getDropdownValue().equals(currentValue)) {
                current = k;
                break;
            }
        }
        float yaw = PlotPlacementNudgeUtil.getPlayerYawRadians(ref, store);
        for (int tried = 1; tried <= options.size(); tried++) {
            PlotTokenPlacementOption chosen = options.get(Math.floorMod(current + tried, options.size()));
            if (chosen.isMovePlot()) {
                PlotPlacementSession moveSession =
                    PlotPlacementSessionFactory.createFromOption(session.getWorld(), session.getAnchor(), chosen, plugin, yaw);
                if (moveSession == null) {
                    continue; // that building can no longer be moved
                }
                session.setConstructionId(moveSession.getConstructionId());
                session.setMovePlotId(moveSession.getMovePlotId());
                session.setMoveViaToken(true);
                session.setRotationSteps(moveSession.getRotationSteps());
            } else {
                session.setConstructionId(chosen.getConstructionId());
                session.setMovePlotId(null);
                session.setMoveViaToken(false);
                session.setRotationSteps(PlotPlacementSessionFactory.initialRotationSteps(plugin, chosen.getConstructionId(), yaw));
            }
            session.setCommitError(null);
            return true;
        }
        return false;
    }

    /** Whether Style has anything to switch to. */
    static boolean severalBuildings(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return false;
        }
        CombinedItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        return PlotTokenInventory.listPlacementOptions(plugin, inv).size() > 1;
    }

    /** Moves the ghost {@code blocks} steps for one repeating action. */
    static void applyBlocks(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session,
                            @Nonnull String action, int blocks) {
        if (blocks <= 0) {
            return;
        }
        if (!CAMERA_ONLY.contains(action)) {
            session.setCommitError(null);
            session.setConfirmArmed(false);
        }
        switch (action) {
            case AetherhavenInputActions.RAISE -> session.nudge(0, blocks, 0);
            case AetherhavenInputActions.LOWER -> session.nudge(0, -blocks, 0);
            case AetherhavenInputActions.PAN_FORWARD -> session.addBirdsEyePan(0, -blocks);
            case AetherhavenInputActions.PAN_BACK -> session.addBirdsEyePan(0, blocks);
            case AetherhavenInputActions.PAN_LEFT -> session.addBirdsEyePan(-blocks, 0);
            case AetherhavenInputActions.PAN_RIGHT -> session.addBirdsEyePan(blocks, 0);
            case AetherhavenInputActions.ZOOM_IN ->
                session.setOverheadDistance(session.getOverheadDistance() - PlotPlacementCameraUtil.DISTANCE_STEP * blocks);
            case AetherhavenInputActions.ZOOM_OUT ->
                session.setOverheadDistance(session.getOverheadDistance() + PlotPlacementCameraUtil.DISTANCE_STEP * blocks);
            default -> {
                GhostNudge.Direction dir = switch (action) {
                    case AetherhavenInputActions.NUDGE_FORWARD -> GhostNudge.Direction.FORWARD;
                    case AetherhavenInputActions.NUDGE_BACK -> GhostNudge.Direction.BACK;
                    case AetherhavenInputActions.NUDGE_LEFT -> GhostNudge.Direction.LEFT;
                    default -> GhostNudge.Direction.RIGHT;
                };
                boolean overhead = session.getControlMode() == PlotPlacementSession.ControlMode.OVERHEAD;
                int[] step = GhostNudge.step(dir, overhead, PlotPlacementNudgeUtil.getPlayerYawRadians(ref, store));
                session.nudge(step[0] * blocks, 0, step[1] * blocks);
            }
        }
    }

    /** Applies the repeats a held key is owed. Called every tick on the world thread, outside the store's processing. */
    static void applyRepeats(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull UUID id,
                             @Nonnull PlotPlacementSession session) {
        Map<String, Integer> applied = APPLIED.get(id);
        if (applied == null || applied.isEmpty()) {
            return;
        }
        boolean changed = false;
        for (Map.Entry<String, Integer> held : applied.entrySet()) {
            if (!ToolActionRouter.isHeld(id, held.getKey())) {
                applied.remove(held.getKey());
                continue;
            }
            long heldMs = (long) (ToolActionRouter.heldSeconds(id, held.getKey()) * 1000);
            int due = GhostNudge.blocksDue(heldMs);
            if (due > held.getValue()) {
                applyBlocks(ref, store, session, held.getKey(), due - held.getValue());
                held.setValue(due);
                changed = true;
            }
        }
        if (changed) {
            afterChange(ref, store, session);
        }
    }

    /** Refreshes the ghost, and the overhead camera so it follows the building. */
    static void afterChange(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session) {
        PlotPlacementService.refreshPreview(ref, store, session);
        if (session.getControlMode() == PlotPlacementSession.ControlMode.OVERHEAD) {
            session.clearBirdsEyeSnapshot();
            PlotPlacementService.applyOverheadCamera(ref, store, session, session.getOverheadDistance(), overheadPitch(session));
            UUID id = store.getComponent(ref, PlayerRef.getComponentType()) instanceof PlayerRef pr ? pr.getUuid() : null;
            if (id != null) {
                CAMERA.add(id);
            }
        }
    }

    static float overheadPitch(@Nonnull PlotPlacementSession session) {
        float[] p = PlotPlacementCameraUtil.OVERHEAD_PITCHES;
        return p[Math.floorMod(session.getOverheadAngle(), p.length)];
    }

    /** Clears the ghost and ends the placement, giving the player their movement and camera back. */
    static void end(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef,
                    @Nonnull PlotPlacementSession session) {
        PlotPlacementService.endSession(ref, store, session);
        release(ref, store, playerRef);
    }

    /** Unfreezes, restores the camera and forgets held keys for a player this controller had taken over. */
    static void release(@Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull PlayerRef playerRef) {
        UUID id = playerRef.getUuid();
        clearHeld(playerRef);
        if (FROZEN.remove(id)) {
            MovementManager movement = accessor.getComponent(ref, MovementManager.getComponentType());
            if (movement != null) {
                movement.resetDefaultsAndUpdate(ref, accessor);
            }
        }
        if (CAMERA.remove(id)) {
            PlotPlacementCameraUtil.resetToPlayerCamera(playerRef);
        }
    }

    private static void clearHeld(@Nullable PlayerRef playerRef) {
        if (playerRef != null) {
            APPLIED.remove(playerRef.getUuid());
        }
    }

    /** Holds the player still for Move and Overhead modes. Re-checked every tick, since other systems may reset speed. */
    static void holdStill(@Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull PlayerRef playerRef) {
        MovementManager movement = accessor.getComponent(ref, MovementManager.getComponentType());
        if (movement == null) {
            return;
        }
        MovementSettings settings = movement.getSettings();
        if (FROZEN.contains(playerRef.getUuid()) && settings.baseSpeed == 0f && settings.jumpForce == 0f
            && settings.horizontalFlySpeed == 0f && settings.verticalFlySpeed == 0f) {
            return;
        }
        settings.baseSpeed = 0f;
        settings.jumpForce = 0f;
        settings.horizontalFlySpeed = 0f;
        settings.verticalFlySpeed = 0f;
        movement.update(playerRef.getPacketHandler());
        FROZEN.add(playerRef.getUuid());
    }

    /** Lets a walking player move again (Walk mode) without ending anything else. */
    static void letWalk(@Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull PlayerRef playerRef) {
        if (FROZEN.remove(playerRef.getUuid())) {
            MovementManager movement = accessor.getComponent(ref, MovementManager.getComponentType());
            if (movement != null) {
                movement.resetDefaultsAndUpdate(ref, accessor);
            }
        }
        if (CAMERA.remove(playerRef.getUuid())) {
            PlotPlacementCameraUtil.resetToPlayerCamera(playerRef);
        }
    }

    /** The building's name for the window. */
    @Nonnull
    static String buildingName(@Nonnull PlotPlacementSession session) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        ConstructionDefinition def = plugin != null ? plugin.getConstructionCatalog().get(session.getConstructionId()) : null;
        return def != null ? def.getDisplayName() : session.getConstructionId();
    }

    static void forget(@Nonnull UUID id) {
        APPLIED.remove(id);
        FROZEN.remove(id);
        CAMERA.remove(id);
    }
}
