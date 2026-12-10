package com.hexvane.aetherhaven.placement;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.ConstructionDefinition;
import com.hexvane.aetherhaven.construction.assembly.PlotAssemblyPreviewSystem;
import com.hexvane.aetherhaven.plot.PlotTokenInventory;
import com.hexvane.aetherhaven.prefab.PrefabBlockCheck;
import com.hexvane.aetherhaven.prefab.PrefabResolveUtil;
import com.hexvane.aetherhaven.quest.QuestProgressionService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * What a plot placement does, whichever way it is driven: refreshing the preview, turning the building, the overhead
 * camera and the final placement. Shared by {@link com.hexvane.aetherhaven.ui.PlotPlacementPage} and the key-driven
 * flow ({@link PlotPlacementControls}). Everything here runs on the world thread, never inside a ticking system: the
 * preview writes hologram transforms and the checks read chunks.
 */
public final class PlotPlacementService {
    private PlotPlacementService() {}

    /** Re-sends the ghost and the footprint outline, and records whether the building can go where it is. */
    public static void refreshPreview(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        if (plugin == null) {
            return;
        }
        ConstructionDefinition def = plugin.getConstructionCatalog().get(session.getConstructionId());
        if (def == null) {
            clearAll(pr, session);
            return;
        }
        String unloaded = unloadedBlocksError(def);
        if (unloaded != null) {
            clearAll(pr, session);
            session.setValidationError(unloaded);
            return;
        }
        IPrefabBuffer buf = resolvePrefabBuffer(def.getPrefabPath());
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        if (buf == null || uc == null) {
            clearAll(pr, session);
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = TownPlayerResolution.resolveTownForPlotPlacement(tm, world.getName(), uc.getUuid(), session.getAnchor());
        String placementErr;
        if (town == null) {
            placementErr = "You need a town (place a charter) first.";
        } else if (!town.playerCanPlacePlots(uc.getUuid())) {
            placementErr = "You do not have permission to place buildings for this town.";
        } else {
            placementErr = PlotPlacementValidator.validate(
                world, tm, town, uc.getUuid(), session.getAnchor(), session.getPrefabYaw(), def, plugin, session.getMovePlotId()
            );
        }
        session.setValidationError(placementErr);
        Vector3i prefabOrigin = def.resolvePrefabAnchorWorld(session.getAnchor(), session.getPrefabYaw());
        PlotFootprintRecord fp = PlotFootprintUtil.computeFootprint(prefabOrigin, session.getPrefabYaw(), buf, def);
        if (pr != null) {
            boolean placerNeedFull = needsFullPreview(session);
            syncClientPrefabPreview(pr, def, prefabOrigin, session);
            PlotPlacementPreviewSync.syncSpectators(world, uc.getUuid(), session, def, prefabOrigin, placerNeedFull);
            PlotPlacementWireframeOverlay.send(pr, fp, placementErr == null, town);
            PlotAssemblyPreviewSystem.repaintFrontierAfterExternalDebugClear(ref, store);
        }
    }

    private static boolean needsFullPreview(@Nonnull PlotPlacementSession session) {
        return !session.isClientPreviewActive()
            || !session.getConstructionId().equals(session.getLastPreviewConstructionId())
            || session.getRotationSteps() != session.getLastPreviewRotationSteps();
    }

    private static void syncClientPrefabPreview(
        @Nonnull PlayerRef pr, @Nonnull ConstructionDefinition def, @Nonnull Vector3i prefabOriginWorld, @Nonnull PlotPlacementSession session
    ) {
        Vector3i floored = PlotPlacementClientPrefabPreview.flooredClientPreviewOrigin(prefabOriginWorld, session, session.getPrefabYaw());
        if (needsFullPreview(session)) {
            boolean ok = PlotPlacementClientPrefabPreview.sendFull(
                pr, def.getPrefabPath(), session.getRotationSteps(), prefabOriginWorld, session.getPrefabYaw(), session
            );
            if (!ok) {
                clearClientPrefabPreview(pr, session);
                return;
            }
            session.markClientPreviewShown(
                session.getConstructionId(),
                session.getRotationSteps(),
                PlotPlacementClientPrefabPreview.flooredClientPreviewOrigin(prefabOriginWorld, session, session.getPrefabYaw())
            );
            return;
        }
        Vector3i last = session.getLastPreviewOriginFloored();
        if (last != null && last.equals(floored)) {
            return;
        }
        PlotPlacementClientPrefabPreview.Payload payload = session.getClientPrefabPreviewPayload();
        if (payload != null) {
            PlotPlacementClientPrefabPreview.sendPositionOnly(pr, prefabOriginWorld, payload, session.getPrefabYaw(), session);
        }
        session.setLastPreviewOriginFloored(floored);
    }

    /** Hides the ghost from the placer and everyone watching, and forgets what the client was shown. */
    public static void clearClientPrefabPreview(@Nonnull PlayerRef pr, @Nonnull PlotPlacementSession session) {
        PlotPlacementPreviewSync.hideSpectators(session.getWorld(), pr.getUuid(), session);
        Ref<EntityStore> entityRef = pr.getReference();
        if (entityRef != null) {
            PlotPlacementClientPrefabPreview.clearWorldPreview(entityRef.getStore(), session);
        }
        if (session.isClientPreviewActive()) {
            PlotPlacementClientPrefabPreview.hide(pr);
        }
        session.markClientPreviewHidden();
        PlotPlacementClientPrefabPreview.clearSessionCache(session);
    }

    private static void clearAll(@Nullable PlayerRef pr, @Nonnull PlotPlacementSession session) {
        if (pr != null) {
            clearClientPrefabPreview(pr, session);
            PlotPlacementWireframeOverlay.clearFor(pr);
        }
    }

    /** Ends the placement: removes the ghost and outline and drops the session. */
    public static void endSession(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session) {
        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        if (pr != null) {
            clearClientPrefabPreview(pr, session);
        }
        PlotPlacementWireframeOverlay.clearFor(pr);
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        if (uc != null && PlotPlacementSessions.get(uc.getUuid()) == session) {
            PlotPlacementSessions.remove(uc.getUuid());
        }
    }

    /** Turns the building 90 degrees clockwise about the centre of its footprint, not its prefab corner. */
    public static void rotate(@Nonnull PlotPlacementSession session) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        ConstructionDefinition def = plugin != null ? plugin.getConstructionCatalog().get(session.getConstructionId()) : null;
        Path prefabPath = def != null ? resolvePrefabAssetPath(def.getPrefabPath()) : null;
        if (def == null || prefabPath == null) {
            session.rotateClockwise90();
            return;
        }
        PlotPlacementRotationUtil.rotateClockwise90PreservingFootprintCenter(session, def, PrefabBufferUtil.getCached(prefabPath));
    }

    /** Frames the overhead camera on the building's footprint (or its sign when the prefab cannot be read). */
    public static void captureOverheadFocus(@Nonnull PlotPlacementSession session) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Vector3i anchor = session.getAnchor();
        ConstructionDefinition def = plugin != null ? plugin.getConstructionCatalog().get(session.getConstructionId()) : null;
        Path prefabPath = def != null ? resolvePrefabAssetPath(def.getPrefabPath()) : null;
        if (def == null || prefabPath == null) {
            session.setBirdsEyeSnapshot(anchor.x + 0.5, anchor.y + 0.5, anchor.z + 0.5);
            return;
        }
        IPrefabBuffer buf = PrefabBufferUtil.getCached(prefabPath);
        Vector3i prefabOrigin = def.resolvePrefabAnchorWorld(anchor, session.getPrefabYaw());
        PlotFootprintRecord fp = PlotFootprintUtil.computeFootprint(prefabOrigin, session.getPrefabYaw(), buf, def);
        session.setBirdsEyeSnapshot(
            (fp.getMinX() + fp.getMaxX() + 1) / 2.0,
            (fp.getMinY() + fp.getMaxY() + 1) / 2.0,
            (fp.getMinZ() + fp.getMaxZ() + 1) / 2.0
        );
    }

    /** Sends the top-down camera looking at the session's focus plus any pan, from {@code distance} blocks up. */
    public static void applyOverheadCamera(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session, float distance
    ) {
        applyOverheadCamera(ref, store, session, distance, (float) (-Math.PI / 2));
    }

    /** As above, looking north at {@code pitch}. */
    public static void applyOverheadCamera(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session, float distance,
        float pitch
    ) {
        if (!session.hasBirdsEyeSnapshot()) {
            captureOverheadFocus(session);
        }
        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        if (pr == null) {
            return;
        }
        if (tc == null) {
            PlotPlacementCameraUtil.resetToPlayerCamera(pr);
            return;
        }
        Vector3d p = tc.getPosition();
        PlotPlacementCameraUtil.applyBirdsEye(
            pr, distance, p.x, p.y, p.z,
            session.getBirdsEyeSnapshotX() + session.getBirdsEyePanX(),
            session.getBirdsEyeSnapshotY(),
            session.getBirdsEyeSnapshotZ() + session.getBirdsEyePanZ(),
            pitch
        );
    }

    /**
     * Places the plot sign (or moves the building) where the session says. Returns null on success, or the reason it
     * could not, already sent to the player (empty when the relocation already explained it). On success the session is left for the caller to end.
     */
    @Nullable
    public static String tryPlace(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session) {
        String err = place(ref, store, session);
        if (err != null && !err.isEmpty()) {
            PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
            if (pr != null) {
                pr.sendMessage(Message.raw(err));
            }
        }
        return err;
    }

    @Nullable
    private static String place(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlotPlacementSession session) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        if (plugin == null || uc == null) {
            return "Aetherhaven is not ready yet.";
        }
        if (session.isMoveMode()) {
            boolean ok = PlotBuildingRelocation.tryCommit(ref, store, session, uc.getUuid());
            if (ok && session.isMoveViaToken()) {
                UUID movePlotId = session.getMovePlotId();
                Player playerMove = store.getComponent(ref, Player.getComponentType());
                CombinedItemContainer invMove =
                    playerMove != null ? InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING) : null;
                if (movePlotId != null && invMove != null) {
                    PlotTokenInventory.consumeMoveToken(invMove, movePlotId);
                }
            }
            // The relocation explains its own refusals in chat.
            return ok ? null : "";
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = TownPlayerResolution.resolveTownForPlotPlacement(tm, world.getName(), uc.getUuid(), session.getAnchor());
        if (town == null) {
            return "You need a town (place a charter) first.";
        }
        if (!town.playerCanPlacePlots(uc.getUuid())) {
            return "You do not have permission to place buildings for this town.";
        }
        ConstructionDefinition def = plugin.getConstructionCatalog().get(session.getConstructionId());
        if (def == null) {
            return "Unknown construction: " + session.getConstructionId();
        }
        if (def.isLegacyPlotSupport()) {
            return "This building now comes from the marketplace.";
        }
        if (def.isNotPlaceable()) {
            return "This building cannot be placed as a plot.";
        }
        String unloaded = unloadedBlocksError(def);
        if (unloaded != null) {
            return unloaded;
        }
        Player player = store.getComponent(ref, Player.getComponentType());
        CombinedItemContainer inv = player != null ? InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING) : null;
        if (inv == null || !PlotTokenInventory.hasPlotToken(inv, def)) {
            return "You need the plot token for this building in your inventory to place it.";
        }
        Vector3i previewAnchor = session.getAnchor();
        Path prefabPathEarly = resolvePrefabAssetPath(def.getPrefabPath());
        PlotPlacementHeights.ResolvedPlacement resolved;
        if (prefabPathEarly != null) {
            resolved = PlotPlacementHeights.resolve(world, previewAnchor, def, session.getPrefabYaw(), PrefabBufferUtil.getCached(prefabPathEarly));
        } else {
            resolved = new PlotPlacementHeights.ResolvedPlacement(previewAnchor, def.resolvePrefabAnchorWorld(previewAnchor, session.getPrefabYaw()));
        }
        Vector3i placedSignPos = resolved.signCell();
        Vector3i buildingAnchor = resolved.buildingPrefabAnchor();
        String err = prefabPathEarly != null
            ? PlotPlacementValidator.validateWithResolvedHeights(
                world, tm, town, uc.getUuid(), previewAnchor, placedSignPos, buildingAnchor, session.getPrefabYaw(), def, plugin,
                session.getMovePlotId()
            )
            : PlotPlacementValidator.validate(
                world, tm, town, uc.getUuid(), previewAnchor, session.getPrefabYaw(), def, plugin, session.getMovePlotId()
            );
        if (err != null) {
            return err;
        }
        if (!tm.isInsideTerritory(town, placedSignPos.x, placedSignPos.z)) {
            return "Plot sign position is outside your town territory.";
        }
        if (!PlotPlacementCommit.canPlacePlotSign(world, placedSignPos, session.getPrefabYaw())) {
            return "The plot sign needs clear space across its full width and height. Move the preview or clear that spot.";
        }
        if (!PlotTokenInventory.consumePlotToken(inv, def)) {
            return "Could not consume plot token (inventory changed?).";
        }
        UUID plotId = UUID.randomUUID();
        boolean placed = PlotPlacementCommit.placePlotSign(
            world, placedSignPos.x, placedSignPos.y, placedSignPos.z, session.getPrefabYaw(), session.getConstructionId(), plotId, store
        );
        if (!placed) {
            inv.addItemStack(PlotTokenInventory.createTokenStack(session.getConstructionId(), 1, null));
            return "Could not place plot sign (blocked or invalid spot).";
        }
        Path prefabPath = prefabPathEarly != null ? prefabPathEarly : resolvePrefabAssetPath(def.getPrefabPath());
        if (prefabPath != null) {
            IPrefabBuffer buf = PrefabBufferUtil.getCached(prefabPath);
            PlotFootprintRecord fp = PlotFootprintUtil.computeFootprint(buildingAnchor, session.getPrefabYaw(), buf, def);
            PlotInstance inst = new PlotInstance(
                plotId, session.getConstructionId(), PlotInstanceState.BLUEPRINTING, fp,
                placedSignPos.x, placedSignPos.y, placedSignPos.z, System.currentTimeMillis()
            );
            inst.captureProductionLayout(def);
            inst.setPrefabWorldPlacement(buildingAnchor.x, buildingAnchor.y, buildingAnchor.z, session.getPrefabYaw());
            town.addPlotInstance(inst);
            // Inside an outpost's ring the plot is the outpost's to build: only its posted crew builds it.
            com.hexvane.aetherhaven.outpost.OutpostUpgradeService.adoptPlacedPlot(town, inst);
        } else {
            PlotFootprintRecord mini = new PlotFootprintRecord(
                placedSignPos.x, placedSignPos.y, placedSignPos.z, placedSignPos.x, placedSignPos.y, placedSignPos.z
            );
            PlotInstance miniPlot = new PlotInstance(
                plotId, session.getConstructionId(), PlotInstanceState.BLUEPRINTING, mini,
                placedSignPos.x, placedSignPos.y, placedSignPos.z, System.currentTimeMillis()
            );
            miniPlot.captureProductionLayout(def);
            miniPlot.setPrefabWorldPlacement(buildingAnchor.x, buildingAnchor.y, buildingAnchor.z, session.getPrefabYaw());
            town.addPlotInstance(miniPlot);
        }
        // The new project appears on a Builder's yard without the player adding it by hand.
        com.hexvane.aetherhaven.workplace.BuildingProjectAutoQueue.offer(town, town.findPlotById(plotId), uc.getUuid());
        QuestProgressionService.onConstructionPlaced(plugin, town, session.getConstructionId());
        tm.updateTown(town);
        PlayerRef pr = store.getComponent(ref, PlayerRef.getComponentType());
        if (pr != null) {
            pr.sendMessage(Message.translation("aetherhaven_world_debug.aetherhaven.plotSign.placed"));
        }
        return null;
    }

    /**
     * The prefab file, or null when it is missing or names a block or fluid that is not loaded. Everything here runs
     * on the world thread, where the engine's reader would stop the world on such a name (see {@link PrefabBlockCheck});
     * the file is checked as it is now, not as it was when the catalog loaded.
     */
    @Nullable
    public static Path resolvePrefabAssetPath(@Nullable String key) {
        Path path = PrefabResolveUtil.resolvePrefabPath(key);
        return path != null && PrefabBlockCheck.missing(path).isEmpty() ? path : null;
    }

    @Nullable
    public static IPrefabBuffer resolvePrefabBuffer(@Nullable String key) {
        return resolvePrefabAssetPath(key) != null ? PrefabResolveUtil.resolvePrefabBuffer(key) : null;
    }

    /** The player-facing refusal for a prefab that names blocks that are not loaded, or null when it names none. */
    @Nullable
    public static String unloadedBlocksError(@Nonnull ConstructionDefinition def) {
        List<String> missing = PrefabBlockCheck.missing(PrefabResolveUtil.resolvePrefabPath(def.getPrefabPath()));
        return missing.isEmpty() ? null : "This building cannot be placed: its prefab names blocks that do not exist: " + missing;
    }
}
