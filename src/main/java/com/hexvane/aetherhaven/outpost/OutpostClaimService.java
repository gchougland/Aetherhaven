package com.hexvane.aetherhaven.outpost;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.ModScheduler;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.landmark.LandmarkBox;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarkRotation;
import com.hexvane.aetherhaven.landmark.LandmarkState;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.landmark.OutpostPlan;
import com.hexvane.aetherhaven.map.TownBorderMapOverlayService;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownSaveCoordinator;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Claiming a cleared landmark with the Town Standard, lowering the standard, and what happens to a town's outposts
 * when it dissolves (design 8). Every method runs on the world thread.
 *
 * <p><b>The write (8.4).</b> The town's {@code outposts} row is the authority and is written first; the landmark's
 * {@code CLAIMED} state and {@code claimedBy} mirror it; both files are then saved at once. {@link #reconcile} mends
 * the mirror after a crash between the two.
 */
public final class OutpostClaimService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    public static final String LANG = "aetherhaven_outposts.";
    public static final String STANDARD_ITEM = "Aetherhaven_Town_Standard";
    public static final String RAISED_BLOCK = "Aetherhaven_Town_Standard_Raised";
    /** The landmark socket, owned by the recognition stage. Only ever detected here, never placed. */
    public static final String SOCKET_BLOCK = "Aetherhaven_Landmark_Socket";
    /** A stand-in socket that only {@code /ah outpost socket} places, so claiming can be tried without recognition. */
    public static final String TEST_SOCKET_BLOCK = "Aetherhaven_Outpost_Test_Socket";
    /** The landmark addon data namespace holding cleanup that waits for unloaded chunks. */
    public static final String ADDON_NAMESPACE = "aetherhaven:outpost";
    private static final String CLEANUP = "cleanup";
    private record PurchaseQuote(UUID town, UUID landmark, int price, int beds, long expires) {}
    private static final Map<UUID, PurchaseQuote> PURCHASE_QUOTES = new HashMap<>();

    static synchronized boolean confirmPurchase(UUID buyer, UUID town, UUID landmark, int price, int beds, long now) {
        PURCHASE_QUOTES.values().removeIf(quote -> quote.expires() <= now);
        PurchaseQuote previous = PURCHASE_QUOTES.remove(buyer);
        if (previous != null && previous.town().equals(town) && previous.landmark().equals(landmark) && previous.price() == price && previous.beds() == beds) {
            return true;
        }
        PURCHASE_QUOTES.put(buyer, new PurchaseQuote(town, landmark, price, beds, now + 10_000));
        return false;
    }

    /** Test seam for {@code /ah outpost level}: a town level to use instead of the real one, or null. */
    @Nullable
    private static volatile Integer levelOverride;

    private OutpostClaimService() {}

    /** The result of a player's action: whether it happened, and the line to show them. */
    public record Outcome(boolean ok, @Nonnull Message message, @Nullable OutpostClaimRules.Refusal refusal) {}

    public static void setLevelOverrideForTests(@Nullable Integer level) {
        levelOverride = level;
    }

    @Nonnull
    static Message text(@Nonnull String key) {
        return Message.translation(LANG + key);
    }

    public static boolean isSocketBlockId(@Nullable String blockId) {
        return SOCKET_BLOCK.equals(blockId) || TEST_SOCKET_BLOCK.equals(blockId);
    }

    public static int townLevel(@Nonnull TownRecord town) {
        Integer forced = levelOverride;
        return forced != null ? forced : TownPopulation.levelFor(TownPopulation.count(town));
    }

    // ------------------------------------------------------------------------------------------------------------
    // Finding the landmark of a socket

    /** The socket cells {@code [x, y, z, yaw]} the landmark's type gives for where the ruin stands. */
    @Nonnull
    public static List<int[]> socketCells(@Nonnull LandmarkRecord record) {
        LandmarkType type = Landmarks.typeOf(record);
        List<int[]> out = new ArrayList<>();
        if (type == null) {
            return out;
        }
        LandmarkRotation.Placement placement =
            new LandmarkRotation.Placement(record.originX(), record.originY(), record.originZ(), record.rotation());
        for (LandmarkType.Socket socket : type.sockets()) {
            out.add(LandmarkRotation.socketInWorld(socket, placement));
        }
        return out;
    }

    /**
     * The landmark a socket block at this cell belongs to: the one whose type puts a socket exactly there, else the
     * single landmark whose footprint holds the cell (the recognition stage may use a cell the type does not list).
     */
    @Nullable
    public static LandmarkRecord landmarkForSocket(@Nonnull World world, int x, int y, int z) {
        // The cell the recognition stage saved wins: a yard socket can sit a few blocks from where the type puts it.
        LandmarkRecord saved = com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets.landmarkAt(world, x, y, z);
        if (saved != null) {
            return saved;
        }
        List<LandmarkRecord> all = LandmarkRegistry.all(world);
        for (LandmarkRecord r : all) {
            for (int[] cell : socketCells(r)) {
                if (cell[0] == x && cell[1] == y && cell[2] == z) {
                    return r;
                }
            }
        }
        LandmarkRecord only = null;
        for (LandmarkRecord r : LandmarkRegistry.at(world, x, y, z)) {
            if (only != null) {
                return null;
            }
            only = r;
        }
        return only;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Raising

    /**
     * A player raises a Town Standard on the block at {@code (x, y, z)}.
     *
     * @param consumeItem take one Town Standard from the player (false for the admin test command)
     */
    @Nonnull
    public static Outcome raise(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull UUID playerUuid,
        int x, int y, int z,
        boolean consumeItem
    ) {
        if (!LandmarksFeature.enabled()) {
            return refused(OutpostClaimRules.Refusal.FEATURE_OFF, text("refuse.feature_off"));
        }
        if (!ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
            return refused(OutpostClaimRules.Refusal.NOT_LOADED, text("refuse.not_loaded"));
        }
        // An outpost given up from afar may still have posts and its standard standing here: clear them away first.
        LandmarkRecord waiting = landmarkForSocket(world, x, y, z);
        if (waiting != null && hasCleanup(waiting)) {
            runCleanup(world, waiting);
        }
        BlockType target = ChunkSectionBlockUtil.blockType(world, x, y, z);
        String targetId = target == null ? null : target.getId();
        if (RAISED_BLOCK.equals(targetId)) {
            return refused(OutpostClaimRules.Refusal.ALREADY_CLAIMED, alreadyClaimed(findByStandard(world, plugin, x, y, z)));
        }
        if (!isSocketBlockId(targetId)) {
            return new Outcome(false, text("refuse.not_a_socket"), null);
        }
        LandmarkRecord landmark = landmarkForSocket(world, x, y, z);
        if (landmark == null) {
            return new Outcome(false, text("refuse.no_landmark"), null);
        }
        LandmarkType type = Landmarks.typeOf(landmark);
        OutpostPlan plan = type == null ? null : type.outpost();
        boolean claimable = type != null && type.availableIn(world) && type.claimable() && plan != null && !plan.stages().isEmpty();
        LandmarkBox bounds = landmark.bounds();
        int[] centre = OutpostTerritory.centreOf(bounds);
        int radius = plan == null ? 0 : OutpostTerritory.radiusFor(OutpostTerritory.campRadius(plan), bounds);
        int maxRadius = plan == null ? 0 : OutpostTerritory.radiusFor(OutpostTerritory.largestRadius(plan), bounds);

        List<TempleAttachments.Piece> attachments = null;
        if (claimable && TempleAttachments.TYPE.equals(landmark.type())) {
            attachments = TempleAttachments.discover(world, landmark);
            if (attachments == null) return refused(OutpostClaimRules.Refusal.NOT_LOADED, text("refuse.not_loaded"));
            radius = TempleAttachments.radius(attachments, centre[0], centre[1], radius);
            maxRadius = Math.max(maxRadius, radius);
        }

        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = TownPlayerResolution.resolveActiveTown(world, store, playerRef, tm);
        List<TownRecord> townsInWorld = townsOf(tm, world);
        OutpostClaimRules.Decision decision = OutpostClaimRules.decide(new OutpostClaimRules.Request(
            true,
            landmark.state(),
            claimable,
            landmark.insideTown(),
            landmark.claimedBy(),
            town,
            playerUuid,
            town == null ? 1 : townLevel(town),
            centre[0], centre[1], radius,
            claimable && ringLoaded(world, centre[0], centre[1], radius),
            townsInWorld,
            OutpostClaimRules.DEFAULT_MARGIN), type == null || type.clearable());
        if (!decision.ok()) {
            if (decision.refusal() == OutpostClaimRules.Refusal.NOT_CLEARED && type != null && type.hasTag("temple")) {
                return refused(decision.refusal(), text("refuse.not_cleared_temple"));
            }
            return refused(decision.refusal(), refusalMessage(decision));
        }
        if (hasCleanup(landmark)) {
            // Old posts or an old standard still wait in a chunk that is not loaded.
            return refused(OutpostClaimRules.Refusal.NOT_LOADED, text("refuse.not_loaded"));
        }
        boolean purchase = plan.purchaseGold() > 0;
        List<SettlementBeds.Bed> villageBeds = null;
        if (purchase && SettlementOutpostResidents.species(type) != null) {
            Found existing = findByLandmark(tm, landmark.id());
            if (existing != null) return refused(OutpostClaimRules.Refusal.ALREADY_CLAIMED, alreadyClaimed(existing));
            villageBeds = SettlementBeds.survey(world, bounds);
            if (villageBeds == null) return refused(OutpostClaimRules.Refusal.NOT_LOADED, text("refuse.not_loaded"));
        }
        if (purchase && consumeItem) {
            int price = plan.purchaseGold();
            int bedCount = villageBeds == null ? plan.beds() : villageBeds.size();
            if (!confirmPurchase(playerUuid, town.getTownId(), landmark.id(), price, bedCount, System.currentTimeMillis())) {
                return new Outcome(false, text("purchase.offer").param("name", landmarkName(landmark)).param("price", price).param("beds", bedCount), null);
            }
            CombinedItemContainer bag = InventoryComponent.getCombined(store, playerRef, InventoryComponent.HOTBAR_FIRST);
            if (bag == null || !GoldCoinPayment.trySpend(town, bag, price, town.playerCanSpendTreasuryGold(playerUuid))) {
                return new Outcome(false, text("purchase.short").param("price", price), null);
            }
        } else if (consumeItem && !takeStandard(store, playerRef)) {
            return new Outcome(false, text("refuse.no_standard"), null);
        }

        if (com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets.liftFromFloor(world, landmark, targetId)) {
            y++;
        }
        // The write, in the order of design 8.4: the town's row first, then the landmark's mirror, then both saves.
        OutpostRecord outpost = new OutpostRecord(UUID.randomUUID(), landmark.id(), centre[0], centre[1], radius, maxRadius);
        if (villageBeds != null) outpost.recordSettlementBeds(villageBeds);
        if (attachments != null) {
            outpost.installTempleAttachmentPlan(attachments);
            TempleAttachments.remember(world, landmark, attachments);
        }
        outpost.setStandard(x, y, z, targetId, ChunkSectionBlockUtil.rotationIndex(world, x, y, z));
        outpost.setClaimed(gameSeconds(world), playerUuid);
        if (purchase) {
            outpost.setStage(OutpostRecord.STAGE_CAMP);
        }
        town.addOutpost(outpost);
        tm.updateTown(town);
        UUID townId = town.getTownId();
        LandmarkRegistry.edit(world, landmark.id(), edit -> edit.state(LandmarkState.CLAIMED).claimedBy(townId));
        TownSaveCoordinator.requestImmediateSave(tm);
        ModScheduler.execute(LandmarkRegistry::saveAll);

        ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, RAISED_BLOCK, outpost.replacedRotation(), 0);
        int posts = OutpostBorderPosts.placeAll(world, outpost);
        // The repair is a plot on the town from the moment of the claim (design 10.2); its bill is worked out now,
        // while the ruin is loaded around the player.
        if (purchase) {
            SettlementOutpostResidents.reconcile(world, plugin, town, outpost);
        } else if (OutpostRepairService.ensurePlot(world, plugin, town, outpost) != null) {
            OutpostRepairService.ensureBill(world, plugin, town, outpost);
        }
        tm.updateTown(town);
        OutpostPending.refresh(world, plugin);
        markLandmarksInsideTowns(world, plugin);
        TownBorderMapOverlayService.onWorldTownsChanged(world);
        LandmarkRegistry.postEvent(CuriosityEvents.LANDMARK_CLAIMED, landmark, townId, playerUuid,
            Map.of("outpostId", outpost.id(), "stage", outpost.stage()));
        LOG.atInfo().log("Town %s claimed landmark %s as %s (%d posts, %d waiting)", town.getDisplayName(), landmark,
            outpost, posts, outpost.hasPendingPosts() ? outpost.pendingPosts().size() : 0);
        return new Outcome(true,
            text("claimed").param("name", landmarkName(landmark)).param("posts", Integer.toString(posts)), null);
    }

    @Nonnull
    private static Outcome refused(@Nullable OutpostClaimRules.Refusal why, @Nonnull Message message) {
        return new Outcome(false, message, why);
    }

    @Nonnull
    private static Message alreadyClaimed(@Nullable Found found) {
        return found == null
            ? text("refuse.already_claimed_unknown")
            : text("refuse.already_claimed").param("town", found.town().getDisplayName());
    }

    /** The plain line for a refusal (design 8.2). */
    @Nonnull
    public static Message refusalMessage(@Nonnull OutpostClaimRules.Decision d) {
        OutpostClaimRules.Refusal why = d.refusal();
        if (why == null) {
            return Message.raw("");
        }
        return switch (why) {
            case FEATURE_OFF -> text("refuse.feature_off");
            case NOT_CLAIMABLE -> text("refuse.not_claimable");
            case ALREADY_CLAIMED -> d.other() == null
                ? text("refuse.already_claimed_unknown")
                : text("refuse.already_claimed").param("town", d.other().getDisplayName());
            case NOT_CLEARED -> text("refuse.not_cleared");
            case INSIDE_TOWN -> text("refuse.inside_town");
            case NO_TOWN -> text("refuse.no_town");
            case NO_PERMISSION -> text("refuse.no_permission");
            case LEVEL_TOO_LOW -> text("refuse.level_too_low")
                .param("level", Integer.toString(OutpostClaimRules.firstOutpostLevel()));
            case CAP_REACHED -> text("refuse.cap_reached")
                .param("count", Integer.toString(d.cap())).param("level", Integer.toString(d.level()));
            case TOO_CLOSE_TOWN -> text("refuse.too_close_town")
                .param("town", d.other() == null ? "" : d.other().getDisplayName());
            case TOO_CLOSE_OUTPOST -> text("refuse.too_close_outpost")
                .param("town", d.other() == null ? "" : d.other().getDisplayName());
            case NOT_LOADED -> text("refuse.not_loaded");
        };
    }

    @Nonnull
    private static Message landmarkName(@Nonnull LandmarkRecord r) {
        LandmarkType type = Landmarks.typeOf(r);
        return type != null ? Message.translation(type.nameKey()) : Message.raw(r.type());
    }

    private static boolean ringLoaded(@Nonnull World world, int centreX, int centreZ, int radius) {
        int minCx = ChunkUtil.chunkCoordinate(centreX - radius);
        int maxCx = ChunkUtil.chunkCoordinate(centreX + radius);
        int minCz = ChunkUtil.chunkCoordinate(centreZ - radius);
        int maxCz = ChunkUtil.chunkCoordinate(centreZ + radius);
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (OutpostTerritory.ringTouchesChunk(centreX, centreZ, radius, cx, cz)
                    && ChunkSectionBlockUtil.worldChunkIfInMemory(world, ChunkUtil.indexChunk(cx, cz)) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean takeStandard(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> playerRef) {
        CombinedItemContainer inv = InventoryComponent.getCombined(store, playerRef, InventoryComponent.HOTBAR_FIRST);
        return inv != null && com.hexvane.aetherhaven.backpack.ToolBags.remove(inv, STANDARD_ITEM, 1);
    }

    @Nullable
    private static Long gameSeconds(@Nonnull World world) {
        WorldTimeResource time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        return time == null || time.getGameTime() == null ? null : time.getGameTime().getEpochSecond();
    }

    @Nonnull
    private static List<TownRecord> townsOf(@Nonnull TownManager tm, @Nonnull World world) {
        List<TownRecord> out = new ArrayList<>();
        for (TownRecord t : tm.allTowns()) {
            if (world.getName().equals(t.getWorldName())) {
                out.add(t);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Finding an outpost

    /** An outpost and the town that holds it. */
    public record Found(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {}

    /** The outpost whose standard stands in this cell, or null. */
    @Nullable
    public static Found findByStandard(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, int x, int y, int z) {
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord t : tm.allTowns()) {
            List<OutpostRecord> outposts = t.peekOutposts();
            if (outposts == null || !world.getName().equals(t.getWorldName())) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                int[] at = o.standardPos();
                if (at != null && at[0] == x && at[1] == y && at[2] == z) {
                    return new Found(t, o);
                }
            }
        }
        return null;
    }

    /** The outpost claimed from this landmark, or null. */
    @Nullable
    public static Found findByLandmark(@Nonnull TownManager tm, @Nonnull UUID landmarkId) {
        for (TownRecord t : tm.allTowns()) {
            List<OutpostRecord> outposts = t.peekOutposts();
            if (outposts == null) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                if (landmarkId.equals(o.landmarkId())) {
                    return new Found(t, o);
                }
            }
        }
        return null;
    }

    /** True when the cell is an outpost's standard or one of its boundary posts: fixtures nobody may break. */
    public static boolean isFixtureCell(@Nonnull TownRecord town, int x, int y, int z) {
        List<OutpostRecord> outposts = town.peekOutposts();
        if (outposts == null) {
            return false;
        }
        for (OutpostRecord o : outposts) {
            int[] at = o.standardPos();
            if (at != null && at[0] == x && at[1] == y && at[2] == z) {
                return true;
            }
            for (int[] post : o.posts()) {
                if (post != null && post.length >= 3 && post[0] == x && post[1] == y && post[2] == z) {
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Lowering, abandonment, dissolution

    /**
     * The town's owner lowers the standard at {@code (x, y, z)} (design 8.5). The Town Standard goes back to them.
     */
    @Nonnull
    public static Outcome lowerByPlayer(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull UUID playerUuid,
        int x, int y, int z,
        boolean admin
    ) {
        Found found = findByStandard(world, plugin, x, y, z);
        if (found == null) {
            return new Outcome(false, text("lower.not_an_outpost"), null);
        }
        if (!admin && !found.town().isOwner(playerUuid)) {
            return new Outcome(false, text("lower.not_owner").param("town", found.town().getDisplayName()), null);
        }
        Message name = outpostName(world, found.outpost());
        OutpostPlan plan = OutpostRepairService.planOf(world, found.outpost());
        abandon(world, plugin, found.town(), found.outpost(), playerUuid, "lowered", true);
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (player != null && (plan == null || plan.purchaseGold() == 0)) {
            player.giveItem(new ItemStack(STANDARD_ITEM, 1), playerRef, store);
        }
        return new Outcome(true, text("lower.done").param("name", name), null);
    }

    @Nonnull
    private static Message outpostName(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        UUID id = outpost.landmarkId();
        LandmarkRecord landmark = id == null || !LandmarksFeature.enabled() ? null : LandmarkRegistry.get(world, id);
        return landmark == null ? text("outpost.unnamed") : landmarkName(landmark);
    }

    /**
     * Gives an outpost up: the posts go, the socket comes back, the town's row is deleted and the landmark becomes
     * {@code ABANDONED}. What cannot be reached because its chunk is not loaded is noted on the landmark and done
     * when that chunk loads.
     *
     * @param saveTown false while the town itself is being dissolved (its record is about to be removed)
     */
    public static void abandon(
        @Nonnull World world,
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull TownRecord town,
        @Nonnull OutpostRecord outpost,
        @Nullable UUID playerUuid,
        @Nonnull String reason,
        boolean saveTown
    ) {
        // The repair first: crew home, deposits refunded, the plot off the town's books. No block is touched.
        OutpostRepairService.onAbandon(world, plugin, town, outpost, playerUuid);
        JsonArray waiting = new JsonArray();
        for (int[] cell : OutpostBorderPosts.removeAll(world, outpost)) {
            waiting.add(cleanupRow(cell[0], cell[1], cell[2], OutpostBorderPosts.POST_BLOCK, "", 0));
        }
        int[] at = outpost.standardPos();
        if (at != null) {
            String restore = restorable(outpost.replacedBlock());
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, at[0], at[2])) {
                waiting.add(cleanupRow(at[0], at[1], at[2], RAISED_BLOCK, restore, outpost.replacedRotation()));
            } else {
                applyCleanup(world, at[0], at[1], at[2], RAISED_BLOCK, restore, outpost.replacedRotation());
            }
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        town.removeOutpost(outpost.id());
        if (saveTown) {
            tm.updateTown(town);
            TownSaveCoordinator.requestImmediateSave(tm);
        }
        UUID landmarkId = outpost.landmarkId();
        LandmarkRecord landmark = landmarkId == null || !LandmarksFeature.enabled() ? null : LandmarkRegistry.get(world, landmarkId);
        if (landmark != null) {
            LandmarkRegistry.edit(world, landmark.id(), edit -> {
                edit.state(LandmarkState.ABANDONED).claimedBy(null);
                if (!waiting.isEmpty()) {
                    JsonObject data = edit.addonData(ADDON_NAMESPACE);
                    JsonArray all = data.has(CLEANUP) && data.get(CLEANUP).isJsonArray() ? data.getAsJsonArray(CLEANUP) : new JsonArray();
                    all.addAll(waiting);
                    data.add(CLEANUP, all);
                }
            });
            ModScheduler.execute(LandmarkRegistry::saveAll);
            LandmarkRegistry.postEvent(CuriosityEvents.LANDMARK_ABANDONED, landmark, town.getTownId(), playerUuid,
                Map.of("outpostId", outpost.id(), "reason", reason));
        } else if (!waiting.isEmpty()) {
            LOG.atWarning().log("Outpost %s of %s was given up with %d blocks in unloaded chunks and no landmark to note"
                + " them on; they stay until removed by hand", outpost, town.getDisplayName(), waiting.size());
        }
        OutpostPending.refresh(world, plugin);
        if (saveTown) {
            // Landmarks the ring covered are wild land again. A dissolving town does this once, when it is gone.
            markLandmarksInsideTowns(world, plugin);
            TownBorderMapOverlayService.onWorldTownsChanged(world);
        }
        LOG.atInfo().log("Town %s gave up %s (%s)", town.getDisplayName(), outpost, reason);
    }

    /** Town dissolution (design 8.5): every outpost of the town is abandoned. Call while the town is still whole. */
    public static void onTownDissolving(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town) {
        List<OutpostRecord> outposts = town.peekOutposts();
        if (outposts == null) {
            return;
        }
        for (OutpostRecord outpost : new ArrayList<>(outposts)) {
            abandon(world, plugin, town, outpost, null, "town_dissolved", false);
        }
    }

    /** The block id to put back in the socket cell, or empty for air when it no longer exists. */
    @Nonnull
    private static String restorable(@Nullable String blockId) {
        return blockId != null && BlockType.getAssetMap().getIndex(blockId) >= 0 ? blockId : "";
    }

    @Nonnull
    private static JsonArray cleanupRow(int x, int y, int z, @Nonnull String expect, @Nonnull String set, int rotation) {
        JsonArray row = new JsonArray();
        row.add(x);
        row.add(y);
        row.add(z);
        row.add(expect);
        row.add(set);
        row.add(rotation);
        return row;
    }

    /** Sets the cell to {@code set} (air when empty), but only if it still holds {@code expect}. Loaded cells only. */
    private static void applyCleanup(@Nonnull World world, int x, int y, int z, @Nonnull String expect, @Nonnull String set, int rotation) {
        BlockType here = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (here == null || !expect.equals(here.getId())) {
            return;
        }
        if (set.isEmpty()) {
            ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, 0);
        } else {
            ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, set, rotation, 0);
        }
    }

    /**
     * Old boundary posts in chunks that are not loaded (an upgrade moved the ring while they were away): noted on the
     * landmark and taken away when their chunk loads, only where a post still stands.
     */
    static void queuePostCleanup(@Nonnull World world, @Nonnull OutpostRecord outpost, @Nonnull List<int[]> cells) {
        UUID landmarkId = outpost.landmarkId();
        LandmarkRecord landmark = cells.isEmpty() || landmarkId == null || !LandmarksFeature.enabled() ? null : LandmarkRegistry.get(world, landmarkId);
        if (landmark == null) {
            if (!cells.isEmpty()) {
                LOG.atWarning().log("%d old posts of %s in unloaded chunks have no landmark to be noted on", cells.size(), outpost);
            }
            return;
        }
        JsonArray waiting = new JsonArray();
        for (int[] cell : cells) {
            waiting.add(cleanupRow(cell[0], cell[1], cell[2], OutpostBorderPosts.POST_BLOCK, "", 0));
        }
        LandmarkRegistry.edit(world, landmark.id(), edit -> {
            JsonObject data = edit.addonData(ADDON_NAMESPACE);
            JsonArray all = data.has(CLEANUP) && data.get(CLEANUP).isJsonArray() ? data.getAsJsonArray(CLEANUP) : new JsonArray();
            all.addAll(waiting);
            data.add(CLEANUP, all);
        });
        ModScheduler.execute(LandmarkRegistry::saveAll);
    }

    /** True when the landmark has cleanup waiting for a chunk to load. */
    static boolean hasCleanup(@Nonnull LandmarkRecord r) {
        JsonObject data = r.addonDataView().get(ADDON_NAMESPACE);
        return data != null && data.has(CLEANUP) && data.get(CLEANUP).isJsonArray() && !data.getAsJsonArray(CLEANUP).isEmpty();
    }

    /** The chunks (chunk indices) the landmark's waiting cleanup lies in. */
    static void cleanupChunks(@Nonnull LandmarkRecord r, @Nonnull java.util.Set<Long> out) {
        JsonObject data = r.addonDataView().get(ADDON_NAMESPACE);
        if (data == null || !data.has(CLEANUP) || !data.get(CLEANUP).isJsonArray()) {
            return;
        }
        for (JsonElement e : data.getAsJsonArray(CLEANUP)) {
            if (e.isJsonArray() && e.getAsJsonArray().size() >= 3) {
                JsonArray row = e.getAsJsonArray();
                out.add(ChunkUtil.indexChunkFromBlock(row.get(0).getAsInt(), row.get(2).getAsInt()));
            }
        }
    }

    /** Does the landmark's waiting cleanup wherever its chunk is now loaded. */
    static void runCleanup(@Nonnull World world, @Nonnull LandmarkRecord r) {
        if (!hasCleanup(r)) {
            return;
        }
        LandmarkRegistry.edit(world, r.id(), edit -> {
            JsonObject data = edit.addonData(ADDON_NAMESPACE);
            JsonArray left = new JsonArray();
            for (JsonElement e : data.getAsJsonArray(CLEANUP)) {
                if (!e.isJsonArray() || e.getAsJsonArray().size() < 6) {
                    continue;
                }
                JsonArray row = e.getAsJsonArray();
                int x = row.get(0).getAsInt();
                int y = row.get(1).getAsInt();
                int z = row.get(2).getAsInt();
                if (!ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
                    left.add(row);
                    continue;
                }
                applyCleanup(world, x, y, z, row.get(3).getAsString(), row.get(4).getAsString(), row.get(5).getAsInt());
            }
            if (left.isEmpty()) {
                data.remove(CLEANUP);
            } else {
                data.add(CLEANUP, left);
            }
        });
    }

    // ------------------------------------------------------------------------------------------------------------
    // Keeping landmarks and towns in step

    /**
     * Brings every unclaimed landmark's inside-town mark in step with the land as it is now (design 5): a landmark
     * in a town's land or inside an outpost ring drops from the map and lookups and cannot be claimed, and one
     * whose land was given back (a lowered standard, a dissolved town, sold land) counts as wild land again. Called
     * after a town is founded, buys or sells land, claims or gives up an outpost, or dissolves. A claimed landmark
     * is never marked: it lies in its own ring.
     */
    public static void markLandmarksInsideTowns(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        if (!world.isInThread()) {
            world.execute(() -> markLandmarksInsideTowns(world, plugin));
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (tm == null) {
            return;
        }
        List<TownRecord> towns = townsOf(tm, world);
        for (LandmarkRecord r : LandmarkRegistry.all(world)) {
            if (r.state() == LandmarkState.CLAIMED) {
                continue;
            }
            boolean inside = insideAnyTown(towns, r.bounds());
            if (inside != r.insideTown()) {
                LandmarkRegistry.edit(world, r.id(), edit -> edit.insideTown(inside));
                LOG.atInfo().log(inside ? "Landmark %s now lies inside town land" : "Landmark %s no longer lies inside town land", r);
            }
        }
    }

    /** The same five points the registry tests when a landmark is first registered. */
    static boolean insideAnyTown(@Nonnull List<TownRecord> towns, @Nonnull LandmarkBox box) {
        int midX = (box.minX() + box.maxX()) >> 1;
        int midZ = (box.minZ() + box.maxZ()) >> 1;
        int[][] points = {
            {box.minX(), box.minZ()}, {box.minX(), box.maxZ()}, {box.maxX(), box.minZ()}, {box.maxX(), box.maxZ()}, {midX, midZ}
        };
        for (TownRecord town : towns) {
            for (int[] p : points) {
                if (TownTerritoryClaims.containsBlock(town, p[0], p[1])) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The load time reconcile of design 8.4, and the sweep for a claimed landmark that was forgotten.
     *
     * @return how many landmarks were changed
     */
    public static int reconcile(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        if (!LandmarksFeature.enabled()) {
            return 0;
        }
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (tm == null) {
            return 0;
        }
        List<OutpostReconcile.Row> rows = new ArrayList<>();
        for (TownRecord t : townsOf(tm, world)) {
            List<OutpostRecord> outposts = t.peekOutposts();
            if (outposts != null) {
                for (OutpostRecord o : outposts) {
                    rows.add(new OutpostReconcile.Row(t.getTownId(), o.id(), o.landmarkId()));
                }
            }
        }
        List<OutpostReconcile.LandmarkView> views = new ArrayList<>();
        for (LandmarkRecord r : LandmarkRegistry.all(world)) {
            views.add(new OutpostReconcile.LandmarkView(r.id(), r.state(), r.claimedBy()));
        }
        // No repair exists yet, so a landmark with no owner goes back to cleared.
        List<OutpostReconcile.Action> actions = OutpostReconcile.plan(rows, views, id -> false);
        for (OutpostReconcile.Action a : actions) {
            LandmarkRegistry.edit(world, a.landmarkId(), edit -> edit.state(a.state()).claimedBy(a.townId()));
            LOG.atInfo().log("Outpost reconcile in %s: landmark %s set %s (town %s)", world.getName(), a.landmarkId(),
                a.state(), a.townId());
        }
        markLandmarksInsideTowns(world, plugin);
        return actions.size();
    }
}
