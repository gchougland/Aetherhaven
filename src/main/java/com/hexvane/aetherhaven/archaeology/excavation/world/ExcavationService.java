package com.hexvane.aetherhaven.archaeology.excavation.world;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.archaeology.ArchaeologyCatalog;
import com.hexvane.aetherhaven.archaeology.ArchaeologyLootPolicy;
import com.hexvane.aetherhaven.archaeology.DigSpotService;
import com.hexvane.aetherhaven.archaeology.TownArchaeology;
import com.hexvane.aetherhaven.archaeology.excavation.core.Board;
import com.hexvane.aetherhaven.archaeology.excavation.core.BoardGenerator;
import com.hexvane.aetherhaven.archaeology.excavation.core.Condition;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitLayout;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitLifecycle;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitRules;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSite;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSiteStore;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitWorld;
import com.hexvane.aetherhaven.archaeology.excavation.core.Tool;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The excavation in the world: staking a pit on a dig spot, every stroke, lifting the find, filling the pit in after a
 * day, and putting back any pit cell that does not match its record. Runs on the world thread only, outside tick
 * systems, and never loads a chunk.
 */
public final class ExcavationService {
    /** A pit stays open this many game minutes (one game day) before it is filled in. */
    public static final long LIFETIME_MINUTES = 24L * 60L;
    /** Players within this many blocks of a pit they may work see the dig strip. */
    public static final int HUD_RANGE = 8;
    public static final String LANG = "aetherhaven_dig.";
    static final String FILE_NAME = "excavations.json";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Map<String, PitSiteStore> STORES = new ConcurrentHashMap<>();

    private ExcavationService() {}

    // ------------------------------------------------------------------ store

    /** The pits of this world, read from disk the first time. Null when the file cannot be read (nothing is dug then). */
    @Nullable
    public static PitSiteStore store(@Nonnull World world) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return null;
        }
        PitSiteStore known = STORES.get(world.getName());
        if (known != null) {
            return known;
        }
        Path file = TownManager.pluginData(plugin).resolve("worlds").resolve(safeName(world.getName())).resolve(FILE_NAME);
        try {
            PitSiteStore opened = PitSiteStore.open(file);
            STORES.put(world.getName(), opened);
            return opened;
        } catch (IOException e) {
            LOGGER.atSevere().withCause(e).log("Archaeology: cannot read %s; no pit opens or closes in %s until it is fixed", file, world.getName());
            return null;
        }
    }

    @Nonnull
    static String safeName(@Nonnull String worldName) {
        StringBuilder sb = new StringBuilder();
        for (char c : worldName.toCharArray()) {
            sb.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' ? c : '_');
        }
        return sb.isEmpty() ? "world" : sb.toString();
    }

    /** True when this block belongs to a pit: one of its cells, or a pit block anywhere. Used by the protection. */
    public static boolean protectedCell(@Nonnull World world, int x, int y, int z, @Nullable String blockKey) {
        if (ExcavationIds.isPitBlock(blockKey)) {
            return true;
        }
        PitSiteStore store = STORES.get(world.getName());
        if (store == null) {
            store = store(world);
        }
        return store != null && store.siteAt(x, y, z) != null;
    }

    // ------------------------------------------------------------------ placing

    /** What a pit in this town is judged against besides its blocks. */
    @Nonnull
    public static PitRules.Context context(@Nonnull World world, @Nonnull TownRecord town) {
        List<PitRules.DigBox> plots = new ArrayList<>();
        for (PlotInstance plot : town.getPlotInstances()) {
            if (plot == null) {
                continue;
            }
            PlotFootprintRecord f = plot.toFootprint();
            plots.add(new PitRules.DigBox(f.getMinX(), f.getMinZ(), f.getMaxX(), f.getMaxZ()));
        }
        PitSiteStore store = store(world);
        List<PitLayout> pits = store == null ? List.of() : store.layouts();
        return new PitRules.Context(plots, town.getCharterX(), town.getCharterZ(), pits,
            (x, z) -> TownTerritoryClaims.containsBlock(town, x, z) ? 1 : 0);
    }

    /**
     * A place for a pit that takes in the column (x, z), with its top layer at {@code topY}, or null. Placements are
     * tried in a random order so pits do not all sit the same way round their mound.
     */
    @Nullable
    public static PitLayout findLayout(
        @Nonnull World world, @Nonnull TownRecord town, int x, int topY, int z, @Nullable String moundKey, @Nonnull Random random
    ) {
        PitRules.Context context = context(world, town);
        PitWorld pw = new HytalePitWorld(world);
        List<PitLayout> options = PitLayout.around(x, z, topY);
        Collections.shuffle(options, random);
        for (PitLayout layout : options) {
            if (PitRules.check(pw, layout, context, moundKey) == PitRules.Refusal.OK) {
                return layout;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ staking

    /**
     * A member used a dig spot with a digging tool in the pack: the find is rolled now (the relic promise moves now, as
     * before), the ground under the pit is saved, then the pit is dug into the world. Returns true when a pit opened.
     */
    public static boolean stake(
        @Nonnull World world, @Nonnull Ref<EntityStore> playerRef, @Nonnull TownManager tm, @Nonnull TownRecord town,
        @Nonnull TownArchaeology.DigSpot spot
    ) {
        Store<EntityStore> store = playerRef.getStore();
        PlayerRef identity = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (identity == null) {
            return false;
        }
        UUID uuid = identity.getUuid();
        TownArchaeology state = town.getArchaeology();
        PitSiteStore pits = store(world);
        if (pits == null) {
            tell(identity, Message.translation(LANG + "stake.broken"), NotificationStyle.Warning);
            return false;
        }
        Random random = ThreadLocalRandom.current();
        PitLayout layout = findLayout(world, town, spot.getX(), spot.getY() - 1, spot.getZ(), DigSpotService.DIG_SPOT_BLOCK, random);
        if (layout == null) {
            // The ground round the mound changed since it appeared (or an older mound has no room for a pit). Nothing
            // is rolled; a find an older version held on this mound waits for this player's next dig.
            ArchaeologyLootPolicy.Drop old = spot.heldDrop();
            if (old != null) {
                state.returnFind(uuid, new TownArchaeology.ReturnedFind(old, Condition.PERFECT));
            }
            new HytalePitWorld(world).set(spot.getX(), spot.getY(), spot.getZ(), PitWorld.EMPTY, 0);
            state.removeSpot(spot.getX(), spot.getY(), spot.getZ());
            state.setPendingSpots(state.getPendingSpots() + 1);
            tm.updateTown(town);
            tell(identity, Message.translation(LANG + "stake.disturbed"), NotificationStyle.Default);
            return false;
        }
        int pityBefore = state.getDigsSinceRelic(uuid);
        // A find that went back into the ground for this player comes first, then one an older version held on this
        // mound; only then is a new find rolled (and only a new roll moves the relic promise).
        TownArchaeology.ReturnedFind returned = state.peekReturnedFind(uuid);
        ArchaeologyLootPolicy.Drop drop = returned != null ? returned.drop() : spot.heldDrop();
        boolean wasHeld = drop != null && DigSpotService.itemExists(drop.itemId());
        if (!wasHeld) {
            ArchaeologyCatalog catalog = ArchaeologyCatalog.get();
            drop = ArchaeologyLootPolicy.roll(
                catalog.tiers(), random, pityBefore, catalog.pityDigs(), DigSpotService::itemExists);
        }
        if (drop == null) {
            tell(identity, Message.translation("aetherhaven_archaeology.dig.nothing"), NotificationStyle.Default);
            return false;
        }
        Board board = BoardGenerator.generate(random.nextLong(), BoardGenerator.Size.forFind(drop.relic(), drop.rarity()));
        if (wasHeld && returned != null) {
            board.startCondition(returned.condition);
        }
        PitWorld pw = new HytalePitWorld(world);
        PitSite site = new PitSite(town.getTownId(), uuid, layout, nowMinute(store), board, PitLifecycle.capture(pw, layout, DigSpotService.DIG_SPOT_BLOCK));
        site.setFind(drop.itemId(), drop.count(), drop.tierId(), drop.rarity(), drop.relic(), pityBefore);
        try {
            // On disk before a single block changes, so the ground can always be put back.
            pits.add(site);
        } catch (IOException e) {
            LOGGER.atSevere().withCause(e).log("Archaeology: could not save a new pit; nothing was dug");
            tell(identity, Message.translation(LANG + "stake.broken"), NotificationStyle.Warning);
            return false;
        }
        if (!wasHeld) {
            state.countPity(uuid, drop.relic());
            if (returned != null) {
                // A returned find whose item no longer exists (its pack was removed) is dropped, not kept for ever.
                state.takeReturnedFind(uuid);
            }
        } else if (returned != null) {
            state.takeReturnedFind(uuid);
        }
        state.removeSpot(spot.getX(), spot.getY(), spot.getZ());
        tm.updateTown(town);
        PitLifecycle.apply(pw, site, ExcavationIds::key);
        tell(identity, Message.translation(LANG + "stake.done"), NotificationStyle.Success);
        UiSoundEffects.play2d(playerRef, store, ExcavationIds.SOUND_TROWEL, SoundCategory.SFX, 1f, 0.9f);
        ExcavationHud.show(playerRef, site, Message.translation(LANG + "strip.start"));
        return true;
    }

    /** The find a practice pit shows when it is uncovered. It is never given. */
    static final String PRACTICE_FIND = "Deco_Pot_Clay_Broken";

    /**
     * A member used a practice mound: a pit like any other opens round it, but nothing is rolled, the town keeps no
     * record and the relic promise does not move. The mound stays if there is no room, so it can be moved.
     */
    public static boolean stakePractice(
        @Nonnull World world, @Nonnull Ref<EntityStore> playerRef, @Nonnull TownRecord town, int x, int y, int z
    ) {
        Store<EntityStore> store = playerRef.getStore();
        PlayerRef identity = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (identity == null) {
            return false;
        }
        PitSiteStore pits = store(world);
        if (pits == null) {
            tell(identity, Message.translation(LANG + "stake.broken"), NotificationStyle.Warning);
            return false;
        }
        Random random = ThreadLocalRandom.current();
        PitLayout layout = findLayout(world, town, x, y - 1, z, DigSpotService.PRACTICE_MOUND_BLOCK, random);
        if (layout == null) {
            tell(identity, Message.translation(LANG + "practice.noRoom"), NotificationStyle.Warning);
            return false;
        }
        Board board = BoardGenerator.generate(random.nextLong(), BoardGenerator.Size.forFind(false, "Common"));
        PitWorld pw = new HytalePitWorld(world);
        PitSite site = new PitSite(town.getTownId(), identity.getUuid(), layout, nowMinute(store), board,
            PitLifecycle.capture(pw, layout, DigSpotService.PRACTICE_MOUND_BLOCK));
        site.setFind(PRACTICE_FIND, 1, "practice", "Common", false, 0);
        site.markPractice();
        try {
            pits.add(site);
        } catch (IOException e) {
            LOGGER.atSevere().withCause(e).log("Archaeology: could not save a practice pit; nothing was dug");
            tell(identity, Message.translation(LANG + "stake.broken"), NotificationStyle.Warning);
            return false;
        }
        PitLifecycle.apply(pw, site, ExcavationIds::key);
        tell(identity, Message.translation(LANG + "practice.staked"), NotificationStyle.Success);
        UiSoundEffects.play2d(playerRef, store, ExcavationIds.SOUND_TROWEL, SoundCategory.SFX, 1f, 0.9f);
        ExcavationHud.show(playerRef, site, Message.translation(LANG + "strip.start"));
        return true;
    }

    // ------------------------------------------------------------------ working the pit

    /** A player used a block of a pit with whatever is in their hand. */
    public static void use(
        @Nonnull World world, @Nonnull Ref<EntityStore> playerRef, int x, int y, int z, @Nullable ItemStack inHand
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        PitSiteStore pits = store(world);
        if (plugin == null || pits == null || !playerRef.isValid()) {
            return;
        }
        Store<EntityStore> store = playerRef.getStore();
        PlayerRef identity = store.getComponent(playerRef, PlayerRef.getComponentType());
        Player player = store.getComponent(playerRef, Player.getComponentType());
        if (identity == null || player == null) {
            return;
        }
        PitSite site = pits.siteAt(x, y, z);
        if (site == null) {
            return;
        }
        Tool held = ExcavationIds.tool(inHand == null ? null : inHand.getItemId());
        if ((site.lifted() || held == null) && standsInPit(playerRef, site.layout())) {
            // Nobody is ever stuck in a pit: an empty hand (or a finished dig) climbs out to the rim.
            HytalePitWorld here = new HytalePitWorld(world);
            int[] rim = PitLifecycle.rim(here, site.layout());
            here.climbOut(playerRef, rim[0], rim[1], rim[2]);
            tell(identity, Message.translation(LANG + "climb.out"), NotificationStyle.Default);
            return;
        }
        if (site.lifted()) {
            tell(identity, Message.translation(LANG + "lift.closing"), NotificationStyle.Default);
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        UUID townId = site.townId();
        TownRecord town = townId == null ? null : tm.getTown(townId);
        UUID uuid = identity.getUuid();
        if (town == null) {
            return;
        }
        if (!town.hasMemberOrOwner(uuid)) {
            tell(identity, Message.translation("aetherhaven_archaeology.dig.notMember").param("town", town.getDisplayName()),
                NotificationStyle.Warning);
            return;
        }
        Board board = site.board();
        PitWorld pw = new HytalePitWorld(world);
        if (board.uncovered()) {
            lift(world, playerRef, player, identity, tm, town, pits, site);
            return;
        }
        if (board.tired()) {
            crumble(world, playerRef, player, identity, tm, town, pits, site);
            return;
        }
        Tool tool = held;
        if (tool == null) {
            Message line = Message.translation(LANG + "stroke.needTool");
            tell(identity, line, NotificationStyle.Default);
            ExcavationHud.show(playerRef, site, line);
            return;
        }
        PitLayout layout = site.layout();
        int column = layout.column(x, z);
        Board.Stroke stroke = board.stroke(column, tool);
        Message line = strokeLine(stroke, tool);
        if (stroke.changed()) {
            if (!save(pits, identity)) {
                return;
            }
            PitLifecycle.apply(pw, site, ExcavationIds::key);
            // The rod's pitch still tells the reading: deeper finds answer lower.
            float pitch = tool == Tool.ROD ? 1.3f - 0.1f * Math.min(3, stroke.reading()) : 1f;
            String sound = tool == Tool.ROD ? ExcavationIds.SOUND_ROD : (tool == Tool.BRUSH ? ExcavationIds.SOUND_BRUSH : ExcavationIds.SOUND_TROWEL);
            UiSoundEffects.play2d(playerRef, store, sound, SoundCategory.SFX, 1f, pitch);
        }
        if (stroke.changed() && board.tired()) {
            // That was the last of the Patience and the find is still in the ground: it crumbles now.
            crumble(world, playerRef, player, identity, tm, town, pits, site);
            return;
        }
        if (stroke.outcome() == Board.Outcome.UNCOVERED) {
            UiSoundEffects.play2dUi(playerRef, store, AetherhavenConstants.EVENT_TITLE_SHORT_SUCCESS_SOUND_ID);
            tell(identity, line, NotificationStyle.Success);
        } else if (stroke.conditionLost() > 0 || stroke.outcome() == Board.Outcome.TIRED) {
            if (stroke.conditionLost() > 0) UiSoundEffects.play2d(playerRef, store, ExcavationIds.SOUND_SCRATCH, SoundCategory.SFX, 1f, 1f);
            tell(identity, line, NotificationStyle.Warning);
        }
        ExcavationHud.show(playerRef, site, line);
    }

    @Nonnull
    static Message strokeLine(@Nonnull Board.Stroke stroke, @Nonnull Tool tool) {
        return switch (stroke.outcome()) {
            case PROBED, PROBED_AGAIN -> Message.translation(LANG + "probe." + Math.min(3, stroke.reading()));
            case NO_PROBES -> Message.translation(LANG + "probe.none");
            case WRONG_TOOL -> Message.translation(LANG + (tool == Tool.BRUSH ? "stroke.roots" : "stroke.brushIt"));
            case NOTHING_LEFT -> Message.translation(LANG + "stroke.bed");
            case TIRED -> Message.translation(LANG + "strip.tired");
            case UNCOVERED -> Message.translation(LANG + "strip.uncovered");
            case ALREADY_UNCOVERED -> Message.translation(LANG + "strip.uncovered");
            case REMOVED -> stroke.conditionLost() > 0
                ? Message.translation(LANG + "stroke.scratched").param("lost", Integer.toString(stroke.conditionLost()))
                : Message.translation(LANG + "tool." + tool.name().toLowerCase(java.util.Locale.ROOT));
        };
    }

    private static void lift(
        @Nonnull World world, @Nonnull Ref<EntityStore> playerRef, @Nonnull Player player, @Nonnull PlayerRef identity,
        @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull PitSiteStore pits, @Nonnull PitSite site
    ) {
        String itemId = site.findItemId();
        Store<EntityStore> store = playerRef.getStore();
        UUID uuid = identity.getUuid();
        int condition = site.board().condition();
        if (site.practice()) {
            site.markLifted();
            PitLifecycle.apply(new HytalePitWorld(world), site, ExcavationIds::key);
            save(pits, identity);
            Message line = Message.translation(LANG + "practice.done")
                .param("grade", Message.translation(LANG + "grade." + Condition.grade(condition).id()))
                .param("condition", Integer.toString(condition));
            tell(identity, line, NotificationStyle.Success);
            UiSoundEffects.play2d(playerRef, store, ExcavationIds.SOUND_FIND_FREE, SoundCategory.SFX, 1f, 1f);
            ExcavationHud.finish(playerRef, line);
            return;
        }
        if (itemId == null || !DigSpotService.itemExists(itemId)) {
            site.markLifted();
            save(pits, identity);
            return;
        }
        ItemStack stack = FindCondition.stack(itemId, site.findCount(), condition);
        int count = stack.getQuantity();
        ItemStackTransaction tx = player.giveItem(stack, playerRef, store);
        ItemStack rest = tx.getRemainder();
        int notAdded = ItemStack.isEmpty(rest) ? (tx.succeeded() ? 0 : count) : Math.min(count, rest.getQuantity());
        if (notAdded >= count) {
            tell(identity, Message.translation(LANG + "lift.packFull"), NotificationStyle.Warning);
            return;
        }
        site.markLifted();
        // The find leaves the pit with the player: its stand-in block goes, the pit stays open as dug.
        PitLifecycle.apply(new HytalePitWorld(world), site, ExcavationIds::key);
        try {
            if (notAdded > 0) {
                pits.hold(new PitSiteStore.HeldFind(uuid, itemId, notAdded, condition));
                tell(identity, Message.translation(LANG + "lift.restLater"), NotificationStyle.Default);
            } else {
                pits.save();
            }
        } catch (IOException e) {
            LOGGER.atWarning().withCause(e).log("Archaeology: could not save a lifted pit");
        }
        TownArchaeology state = town.getArchaeology();
        boolean firstRelic = state.recordDig(uuid, site.findRelic(), true);
        if (firstRelic) {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("player", identity.getUsername());
            params.put("item", itemId);
            params.put("_itemId", itemId);
            TownLogService.appendEntry(
                town, new TownLogEntry(VillagerReputationService.currentGameEpochDay(store), DigSpotService.KEY_FIRST_RELIC, params));
        }
        tm.updateTown(town);
        CuriosityEvents.post(CuriosityEvents.ARCHAEOLOGY_UNEARTHED, town.getTownId(), uuid,
            Map.of("itemId", itemId, "rarity", site.findRarity(), "condition", Integer.toString(condition)));
        Condition.Grade grade = Condition.grade(condition);
        Message gradeName = Message.translation(LANG + "grade." + grade.id());
        Message line = Message.translation(LANG + (site.findRelic() ? "lift.relic" : "lift.done"))
            .param("count", Integer.toString(count))
            .param("item", UiMaterialLabels.itemNameMessage(itemId))
            .param("grade", gradeName)
            .param("condition", Integer.toString(condition));
        tell(identity, line, site.findRelic() ? NotificationStyle.Success : NotificationStyle.Default);
        UiSoundEffects.play2d(playerRef, store, ExcavationIds.SOUND_FIND_FREE, SoundCategory.SFX, 1f, 1f);
        UiSoundEffects.play2dUi(playerRef, store, AetherhavenConstants.EVENT_TITLE_SHORT_SUCCESS_SOUND_ID);
        // The dig is finished; the open pit waits out its day as the player left it, then fills in (minute pass).
        ExcavationHud.finish(playerRef, line);
    }

    /**
     * Out of Patience with the find still in the ground: it crumbles. The player gets a handful of earth or stone from
     * the failed-dig list instead, and a relic that was promised stays promised. A practice pit gives nothing.
     */
    private static void crumble(
        @Nonnull World world, @Nonnull Ref<EntityStore> playerRef, @Nonnull Player player, @Nonnull PlayerRef identity,
        @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull PitSiteStore pits, @Nonnull PitSite site
    ) {
        Store<EntityStore> store = playerRef.getStore();
        UUID uuid = identity.getUuid();
        site.markLifted();
        PitLifecycle.apply(new HytalePitWorld(world), site, ExcavationIds::key);
        Message line;
        ArchaeologyLootPolicy.Drop rubble = site.practice() ? null : ArchaeologyLootPolicy.rollFailed(
            ArchaeologyCatalog.get().failedDig(), ThreadLocalRandom.current(), DigSpotService::itemExists);
        try {
            if (rubble != null) {
                ItemStack stack = new ItemStack(rubble.itemId(), rubble.count());
                ItemStackTransaction tx = player.giveItem(stack, playerRef, store);
                ItemStack rest = tx.getRemainder();
                int notAdded = ItemStack.isEmpty(rest) ? (tx.succeeded() ? 0 : rubble.count()) : Math.min(rubble.count(), rest.getQuantity());
                if (notAdded > 0) {
                    pits.hold(new PitSiteStore.HeldFind(uuid, rubble.itemId(), notAdded, -1));
                }
            }
            pits.save();
        } catch (IOException e) {
            LOGGER.atWarning().withCause(e).log("Archaeology: could not save a failed pit");
        }
        if (site.practice()) {
            line = Message.translation(LANG + "practice.failed");
        } else {
            town.getArchaeology().loseFind(uuid, site.findRelic(), site.pityBefore());
            tm.updateTown(town);
            line = rubble == null
                ? Message.translation(LANG + "fail.nothing")
                : Message.translation(LANG + "fail.done")
                    .param("count", Integer.toString(rubble.count()))
                    .param("item", UiMaterialLabels.itemNameMessage(rubble.itemId()));
        }
        tell(identity, line, NotificationStyle.Warning);
        UiSoundEffects.play2d(playerRef, store, ExcavationIds.SOUND_SCRATCH, SoundCategory.SFX, 1f, 0.8f);
        ExcavationHud.finish(playerRef, line);
    }

    /** Fills the pit in now if it can be; removes its record once the ground is back. */
    @Nonnull
    static PitLifecycle.Restore fillIn(@Nonnull World world, @Nonnull PitSiteStore pits, @Nonnull PitSite site) {
        PitLifecycle.Restore result = PitLifecycle.restore(new HytalePitWorld(world), site);
        if (result == PitLifecycle.Restore.DONE) {
            try {
                pits.remove(site);
            } catch (IOException e) {
                LOGGER.atWarning().withCause(e).log("Archaeology: pit %s filled in but its record could not be removed", site.id());
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ the minute pass

    /** Once a game minute: fills in finished and stale pits, keeps open ones true to their record, shows the strip. */
    public static void tick(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        PitSiteStore pits = store(world);
        if (pits == null) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        long now = nowMinute(store);
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        HytalePitWorld pw = new HytalePitWorld(world);
        for (PitSite site : pits.sites()) {
            try {
                PitLayout layout = site.layout();
                if (!pw.loaded(layout.x0(), layout.z0())) {
                    continue;
                }
                UUID townId = site.townId();
                if (ExcavationCheckCommand.CHECK_TOWN.equals(townId)) {
                    // The real-server check's own pit: left for the check's second run, across a restart.
                    continue;
                }
                TownRecord town = townId == null ? null : tm.getTown(townId);
                // Only time fills a pit in; a town that is briefly not known (still loading) changes nothing.
                boolean due = site.expired(now, LIFETIME_MINUTES);
                if (due && !site.lifted()) {
                    expire(pits, site, town, tm);
                }
                if (due) {
                    fillIn(world, pits, site);
                } else if (!site.lifted()) {
                    PitLifecycle.reconcile(pw, site, ExcavationIds::key, ExcavationIds::isPitBlock);
                }
            } catch (RuntimeException e) {
                LOGGER.atWarning().withCause(e).log("Archaeology: pass over pit %s failed", site.id());
            }
        }
        handOverHeld(world, pits);
        ExcavationHud.refresh(world, pits, tm);
    }

    /**
     * A pit stood its full day without its find being lifted. The minigame is required, so the find is never handed
     * over by itself: it goes back into the ground for its finder, and the next mound they stake holds that same find in
     * the condition it had reached. Nothing rolled is lost, and nothing comes out without a dig.
     */
    static void expire(@Nonnull PitSiteStore pits, @Nonnull PitSite site, @Nullable TownRecord town, @Nonnull TownManager tm) {
        UUID owner = site.owner();
        String itemId = site.findItemId();
        site.markLifted();
        if (town != null && owner != null && itemId != null && !site.practice()) {
            ArchaeologyLootPolicy.Drop drop = new ArchaeologyLootPolicy.Drop(
                itemId, site.findCount(), site.findTier(), site.findRarity(), site.findRelic());
            town.getArchaeology().returnFind(owner, new TownArchaeology.ReturnedFind(drop, site.board().condition()));
            tm.updateTown(town);
        }
        try {
            pits.save();
        } catch (IOException e) {
            LOGGER.atWarning().withCause(e).log("Archaeology: could not save an expired pit");
        }
    }

    /** Gives finds that came out while their finder was away, the next time they are in this world with room. */
    static void handOverHeld(@Nonnull World world, @Nonnull PitSiteStore pits) {
        if (pits.held().isEmpty()) {
            return;
        }
        for (PlayerRef playerRef : world.getPlayerRefs()) {
            Ref<EntityStore> ref = playerRef.getReference();
            if (ref == null || !ref.isValid()) {
                continue;
            }
            Store<EntityStore> store = ref.getStore();
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player == null) {
                continue;
            }
            for (PitSiteStore.HeldFind find : pits.held()) {
                if (!playerRef.getUuid().toString().equals(find.owner) || find.itemId == null || !DigSpotService.itemExists(find.itemId)) {
                    continue;
                }
                ItemStack stack = FindCondition.stacks(find.itemId) || find.condition < 0
                    ? new ItemStack(find.itemId, Math.max(1, find.count))
                    : FindCondition.stack(find.itemId, 1, find.condition);
                ItemStackTransaction tx = player.giveItem(stack, ref, store);
                if (!tx.succeeded() || !ItemStack.isEmpty(tx.getRemainder())) {
                    continue;
                }
                try {
                    pits.handedOver(find);
                } catch (IOException e) {
                    LOGGER.atWarning().withCause(e).log("Archaeology: could not save a handed-over find");
                }
                tell(playerRef, Message.translation(LANG + "held.given").param("item", UiMaterialLabels.itemNameMessage(find.itemId)),
                    NotificationStyle.Default);
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Game minutes since the game epoch. */
    public static long nowMinute(@Nonnull Store<EntityStore> store) {
        WorldTimeResource wtr = store.getResource(WorldTimeResource.getResourceType());
        return wtr == null ? 0L : Math.floorDiv(wtr.getGameTime().getEpochSecond(), 60L);
    }

    /** The open pit nearest to a player within range that they may work, or null. */
    @Nullable
    static PitSite nearestOpen(@Nonnull PitSiteStore pits, @Nonnull Ref<EntityStore> ref, @Nonnull UUID player, @Nonnull TownManager tm) {
        TransformComponent transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            return null;
        }
        Vector3d at = transform.getPosition();
        int x = (int) Math.floor(at.x());
        int z = (int) Math.floor(at.z());
        PitSite best = null;
        int bestDist = Integer.MAX_VALUE;
        for (PitSite site : pits.sites()) {
            if (site.lifted()) {
                continue;
            }
            int d = site.layout().distanceTo(x, z);
            if (d > HUD_RANGE || Math.abs(at.y() - site.layout().topY()) > HUD_RANGE || d >= bestDist) {
                continue;
            }
            UUID townId = site.townId();
            TownRecord town = townId == null ? null : tm.getTown(townId);
            if (town == null || !town.hasMemberOrOwner(player)) {
                continue;
            }
            best = site;
            bestDist = d;
        }
        return best;
    }

    /** True when the player's feet are inside the pit, below the old ground surface. */
    static boolean standsInPit(@Nonnull Ref<EntityStore> ref, @Nonnull PitLayout layout) {
        TransformComponent transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            return false;
        }
        Vector3d at = transform.getPosition();
        int x = (int) Math.floor(at.x());
        int z = (int) Math.floor(at.z());
        return layout.containsColumn(x, z) && at.y() < layout.topY() + 1 - 0.01;
    }

    private static boolean save(@Nonnull PitSiteStore pits, @Nonnull PlayerRef identity) {
        try {
            pits.save();
            return true;
        } catch (IOException e) {
            LOGGER.atSevere().withCause(e).log("Archaeology: could not save a pit; the stroke is not applied");
            tell(identity, Message.translation(LANG + "stake.broken"), NotificationStyle.Warning);
            return false;
        }
    }

    static void tell(@Nonnull PlayerRef player, @Nonnull Message message, @Nonnull NotificationStyle style) {
        NotificationUtil.sendNotification(player.getPacketHandler(), message, style);
    }
}
