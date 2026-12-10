package com.hexvane.aetherhaven.town;

import com.google.gson.annotations.SerializedName;
import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.construction.ConstructionCatalog;
import com.hexvane.aetherhaven.difficulty.DifficultyResolver;
import com.hexvane.aetherhaven.difficulty.TownDifficultySettings;
import com.hexvane.aetherhaven.gaiadraught.GaiaDraughtState;
import com.hexvane.aetherhaven.production.PlotProductionState;
import com.hexvane.aetherhaven.restaurant.PlotRestaurantState;
import com.hexvane.aetherhaven.production.ProductionCatalog;
import com.hexvane.aetherhaven.production.ProductionEffectiveCatalog;
import com.hexvane.aetherhaven.production.WorkplaceProductionUpgrades;
import com.hexvane.aetherhaven.production.WorkplaceUnlockCatalog;
import com.hexvane.aetherhaven.reputation.VillagerReputationEntry;
import com.hypixel.hytale.logger.HytaleLogger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

public final class TownRecord {
    private Map<String, com.hexvane.aetherhaven.mastery.CoreVillagerMastery> coreVillagerMastery;
    public Map<String, com.hexvane.aetherhaven.mastery.CoreVillagerMastery> getCoreVillagerMastery() {
        if (coreVillagerMastery == null) coreVillagerMastery = new LinkedHashMap<>();
        return coreVillagerMastery;
    }
    private com.hexvane.aetherhaven.alchemy.AlchemyLaboratoryState alchemyLaboratory;
    public com.hexvane.aetherhaven.alchemy.AlchemyLaboratoryState getAlchemyLaboratory() {
        if (alchemyLaboratory == null) alchemyLaboratory = new com.hexvane.aetherhaven.alchemy.AlchemyLaboratoryState();
        return alchemyLaboratory;
    }
    private com.hexvane.aetherhaven.inn.InnOutreach outreach;
    public com.hexvane.aetherhaven.inn.InnOutreach getOutreach() {
        if (outreach == null) outreach = new com.hexvane.aetherhaven.inn.InnOutreach();
        return outreach;
    }

    private com.hexvane.aetherhaven.workplace.TownWorkplaces apprenticeWorkplaces;
    private transient boolean retiredWorkplacesMigrated;
    public com.hexvane.aetherhaven.workplace.TownWorkplaces getApprenticeWorkplaces() {
        if (apprenticeWorkplaces == null) apprenticeWorkplaces = new com.hexvane.aetherhaven.workplace.TownWorkplaces();
        return apprenticeWorkplaces;
    }
    @SerializedName("townsfolkProgress")
    private Map<String, com.hexvane.aetherhaven.townsfolk.TownsfolkProgress> townsfolkProgress = new LinkedHashMap<>();
    private com.hexvane.aetherhaven.economy.TownPayroll payroll;

    public com.hexvane.aetherhaven.economy.TownPayroll getPayroll() {
        if (payroll == null) payroll = new com.hexvane.aetherhaven.economy.TownPayroll();
        return payroll;
    }

    private transient boolean workforceIdentitiesBound;

    public Map<String, com.hexvane.aetherhaven.townsfolk.TownsfolkProgress> getTownsfolkProgress() {
        if (townsfolkProgress == null) townsfolkProgress = new LinkedHashMap<>();
        if (!workforceIdentitiesBound) {
            townsfolkProgress.forEach((id, progress) -> { if (progress != null) progress.bindCharacter(id); });
            workforceIdentitiesBound = true;
        }
        return townsfolkProgress;
    }

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    @SerializedName("townId")
    private String townId;

    @SerializedName("ownerUuid")
    private String ownerUuid;

    @SerializedName("ownerLevelSnapshot")
    private com.hexvane.aetherhaven.leveling.OwnerLevelSnapshot ownerLevelSnapshot;

    public com.hexvane.aetherhaven.leveling.OwnerLevelSnapshot getOwnerLevelSnapshot() { return ownerLevelSnapshot; }
    public void setOwnerLevelSnapshot(com.hexvane.aetherhaven.leveling.OwnerLevelSnapshot snapshot) { ownerLevelSnapshot = snapshot; }

    /** Last known username for {@link #ownerUuid} (for UI when the owner is offline). */
    @Nullable
    @SerializedName("ownerUsername")
    private String ownerUsername;

    @SerializedName("worldName")
    private String worldName;

    @SerializedName("charterX")
    private int charterX;

    @SerializedName("charterY")
    private int charterY;

    @SerializedName("charterZ")
    private int charterZ;

    @SerializedName("tier")
    private int tier;

    @SerializedName("territoryChunkRadius")
    private int territoryChunkRadius;

    /** World chunks owned by this town; empty in legacy saves until migration fills the starter square. */
    @SerializedName("claimedTerritoryChunks")
    private List<ClaimedTerritoryChunkRecord> claimedTerritoryChunks = new ArrayList<>();

    @SerializedName("createdTimeEpochMs")
    private long createdTimeEpochMs;

    @SerializedName("elderSpawned")
    private boolean elderSpawned;

    /** Legacy saves only; migrated into {@link #plotInstances} on load. */
    @SerializedName("plotFootprints")
    @Nullable
    private List<PlotFootprintRecord> plotFootprints;

    @SerializedName("plotInstances")
    private List<PlotInstance> plotInstances = new ArrayList<>();

    @SerializedName("wallSegments")
    private List<WallSegmentRecord> wallSegments = new ArrayList<>();

    @SerializedName("activeQuestIds")
    private List<String> activeQuestIds = new ArrayList<>();

    @SerializedName("completedQuestIds")
    private List<String> completedQuestIds = new ArrayList<>();

    /**
     * Quests the town was given by itself (see {@code autoStart} in quest JSON). Each is given once: a quest that was
     * abandoned is not pushed on the town again. Null in saves from before such quests existed.
     */
    @SerializedName("autoStartedQuestIds")
    @Nullable
    private List<String> autoStartedQuestIds;

    /**
     * Per-quest objective completion for non-{@code journal} objectives. Outer key: quest id; inner: objective id.
     */
    @Nullable
    @SerializedName("questObjectiveProgress")
    private Map<String, Map<String, Boolean>> questObjectiveProgress;

    @Nullable
    @SerializedName("elderEntityUuid")
    private String elderEntityUuid;

    @SerializedName("innActive")
    private boolean innActive;

    @Nullable
    @SerializedName("innkeeperEntityUuid")
    private String innkeeperEntityUuid;

    /**
     * Up to two inn visitor NPC entity UUID strings (see {@link #getInnPoolNpcIds}).
     * Cleared when innkeeper first spawns; repopulated by {@link com.hexvane.aetherhaven.inn.InnPoolSystem}.
     */
    @SerializedName("innPoolNpcIds")
    private List<String> innPoolNpcIds = new ArrayList<>();

    /** Entity UUIDs that must not be removed on inn pool refresh (lock-on-accept). */
    @SerializedName("innLockedEntityUuids")
    private List<String> innLockedEntityUuids = new ArrayList<>();

    /** Last inn pool refresh instant in world game time (ISO-8601), not wall clock. Legacy; see {@link #innPoolLastMorningGameDate}. */
    @Nullable
    @SerializedName("innPoolLastRefreshGameTime")
    private String innPoolLastRefreshGameTime;

    /** Calendar game date (UTC, YYYY-MM-DD) when we last ran the morning inn shuffle; kept for saves readability. */
    @Nullable
    @SerializedName("innPoolLastMorningGameDate")
    private String innPoolLastMorningGameDate;

    /**
     * Game calendar epoch day ({@link LocalDate#toEpochDay()}) when we last ran the morning inn shuffle.
     * Compared to current game date so {@code /time} to the next morning on a new day triggers refresh.
     */
    @Nullable
    @SerializedName("innPoolLastMorningEpochDay")
    private Long innPoolLastMorningEpochDay;

    /**
     * Game calendar epoch day when we last ran the morning inn visitor fill (spawn into open slots).
     * Compared to current game date so fill runs at most once per dawn after refresh.
     */
    @Nullable
    @SerializedName("innPoolLastFillEpochDay")
    private Long innPoolLastFillEpochDay;

    /**
     * NPC role ids (e.g. {@link com.hexvane.aetherhaven.AetherhavenConstants#NPC_MERCHANT}) that must never be chosen
     * when filling the inn visitor pool (e.g. after promotion to a permanent town role).
     */
    @SerializedName("innVisitorPoolExcludedRoleIds")
    private LinkedHashSet<String> innVisitorPoolExcludedRoleIds = new LinkedHashSet<>();

    @Nullable
    @SerializedName("guildMasterEntityUuid")
    private String guildMasterEntityUuid;

    @SerializedName("guildHallActive")
    private boolean guildHallActive;

    /** Entity UUID strings for unhired guild hall adventurers (dawn cycled). */
    @SerializedName("guildHallAdventurerNpcIds")
    private List<String> guildHallAdventurerNpcIds = new ArrayList<>();

    @Nullable
    @SerializedName("guildHallLastMorningEpochDay")
    private Long guildHallLastMorningEpochDay;

    /** Slot indices chosen for today's ~50% guild hall adventurer fill. */
    @SerializedName("guildHallAdventurerFilledSlots")
    private List<Integer> guildHallAdventurerFilledSlots = new ArrayList<>();

    /** Maps adventurer entity UUID string to spawn slot index for the current day. */
    @SerializedName("guildHallAdventurerSlotByNpcId")
    private Map<String, Integer> guildHallAdventurerSlotByNpcId = new LinkedHashMap<>();

    /** Hired guards not yet promoted to tax paying citizens. */
    @SerializedName("hiredGuardRecords")
    private List<HiredGuardRecord> hiredGuardRecords = new ArrayList<>();

    /** Portal tourists and invited residents from the tourist portal. */
    @SerializedName("touristRecords")
    private List<com.hexvane.aetherhaven.tourist.TouristRecord> touristRecords = new ArrayList<>();

    /** Game epoch day for which {@link #touristPlannedSpawnEpochMinutes} was generated. */
    @SerializedName("touristSpawnPlannedDayEpochDay")
    private long touristSpawnPlannedDayEpochDay = Long.MIN_VALUE;

    /** Planned tourist spawn times for the town (epoch minutes); shared across all portals in the town. */
    @SerializedName("touristPlannedSpawnEpochMinutes")
    private List<Long> touristPlannedSpawnEpochMinutes = new ArrayList<>();

    @SerializedName("touristExecutedSpawnEpochMinutes")
    private List<Long> touristExecutedSpawnEpochMinutes = new ArrayList<>();

    /**
     * When false, other players cannot teleport to this town through the visitor portal network. Null or true allows
     * visits.
     */
    @Nullable
    @SerializedName("allowVisitorPortalTravel")
    private Boolean allowVisitorPortalTravel;

    /**
     * When true, only town members see this town in the visitor portal travel list and may teleport here through
     * portals. Null or false shows the town to everyone (subject to {@link #allowVisitorPortalTravel}).
     */
    @Nullable
    @SerializedName("visitorPortalMembersOnly")
    private Boolean visitorPortalMembersOnly;

    /** Optional {@code #RRGGBB} tint for visitor portal travel icons. Null uses a default from the town id. */
    @Nullable
    @SerializedName("visitorPortalNetworkColor")
    private String visitorPortalNetworkColor;

    /**
     * When false, town claim block-break protection is off for this town. Null or true keeps protection on (subject to
     * the server config toggle).
     */
    @Nullable
    @SerializedName("territoryBreakProtection")
    private Boolean territoryBreakProtection;

    /**
     * When false, town claim block-use protection is off for this town (containers, doors, other uses). Null or true
     * keeps protection on (subject to the server config toggle).
     */
    @Nullable
    @SerializedName("territoryUseProtection")
    private Boolean territoryUseProtection;

    @Nullable
    @SerializedName("guardHouseQuestTargetEntityUuid")
    private String guardHouseQuestTargetEntityUuid;

    /** Active entity-scoped quests: quest id â†’ target entity UUID string. */
    @SerializedName("questTargetEntityUuidByQuestId")
    private Map<String, String> questTargetEntityUuidByQuestId;

    /**
     * Landmarks bound to active quests (design 14.2): quest id, then binding name, then landmark UUID string. Null,
     * and absent from the save, while no quest has one.
     */
    @Nullable
    @SerializedName("questLandmarkBindings")
    private Map<String, Map<String, String>> questLandmarkBindings;

    /** Per-entity quest completions for {@code repeat.mode: per_entity} quests. */
    @SerializedName("questCompletedEntityUuids")
    private Map<String, List<String>> questCompletedEntityUuids;

    /** Shared town treasury balance (gold coins); all treasury blocks in this town read/write this. */
    @SerializedName("treasuryGoldCoinCount")
    private long treasuryGoldCoinCount;

    /** Per player gold stored in player shop safes from their listing sales. Key: player UUID string. */
    @Nullable
    @SerializedName("playerShopSafeGoldByPlayerUuid")
    private Map<String, Long> playerShopSafeGoldByPlayerUuid;

    /** Dawn-aligned game epoch day when daily treasury tithe was last applied ({@link com.hexvane.aetherhaven.reputation.VillagerReputationService#currentGameEpochDay}). */
    @Nullable
    @SerializedName("treasuryLastTaxEpochDay")
    private Long treasuryLastTaxEpochDay;

    /**
     * {@link java.time.LocalDate#toEpochDay()} of {@link com.hypixel.hytale.server.core.modules.time.WorldTimeResource#getGameDateTime}
     * when automatic morning tithe last ran. Prevents double collection when sunrise crosses during the same in-game
     * calendar date while {@code treasuryLastTaxEpochDay} (dawn-aligned) advances.
     */
    @Nullable
    @SerializedName("treasuryLastTaxGameLocalDateEpochDay")
    private Long treasuryLastTaxGameLocalDateEpochDay;

    /**
     * Outer key: player UUID string. Inner key: villager NPC entity UUID string.
     * Values: reputation, daily talk tracking, milestone rewards.
     */
    @Nullable
    @SerializedName("playerVillagerReputation")
    private Map<String, Map<String, VillagerReputationEntry>> playerVillagerReputation;

    @SerializedName("halloweenGame")
    private com.hexvane.aetherhaven.halloween.HalloweenGameState halloweenGame;

    @SerializedName("halloweenRescue")
    private com.hexvane.aetherhaven.rescue.HalloweenRescueReceipt halloweenRescue;

    public synchronized com.hexvane.aetherhaven.rescue.HalloweenRescueReceipt halloweenRescue() {
        if(halloweenRescue==null)halloweenRescue=new com.hexvane.aetherhaven.rescue.HalloweenRescueReceipt();
        return halloweenRescue;
    }

    public com.hexvane.aetherhaven.halloween.HalloweenGameState halloweenGame() {
        if (halloweenGame == null) halloweenGame = new com.hexvane.aetherhaven.halloween.HalloweenGameState();
        return halloweenGame;
    }

    /**
     * Key: {@code NPCComponent} role name (e.g. {@code Aetherhaven_Merchant}). Town-wide gift history; use
     * {@link VillagerGiftLogEntry#getGiverPlayerUuid()} to show the viewing player's entries.
     */
    @Nullable
    @SerializedName("villagerGiftLogByRoleId")
    private Map<String, List<VillagerGiftLogEntry>> villagerGiftLogByRoleId;

    /** Persisted town event log for the town records shelf. */
    @Nullable
    @SerializedName("townLog")
    private List<TownLogEntry> townLog;

    /**
     * Last known town resident NPCs (role id, binding kind, job plot, entity UUID) for revival UI and saves
     * when entities are unloaded or missing.
     */
    @SerializedName("residentNpcRecords")
    private List<ResidentNpcRecord> residentNpcRecords = new ArrayList<>();

    /**
     * Entity UUIDs replaced by revive/reset/respawn this session. Not saved â€” used to despawn old copies when their
     * chunks load again.
     */
    private transient LinkedHashSet<String> supersededEntityUuids;

    /**
     * Where each posted NPC is supposed to be, keyed by npcKey ({@code townsfolk:<characterId>},
     * {@code villager:<role>}, {@code guard:<characterId>}). Null, and absent from the save, until an NPC is first
     * posted: an NPC with no entry is in town as a resident. See {@link com.hexvane.aetherhaven.posting.Postings}.
     */
    @Nullable
    @SerializedName("postings")
    private Map<String, com.hexvane.aetherhaven.posting.NpcPosting> postings;

    /** Last known world positions for town residents (keyed by entity uuid in each row). */
    @SerializedName("residentLastKnownPositions")
    private List<ResidentLastKnownPosition> residentLastKnownPositions = new ArrayList<>();

    /**
     * Player-visible name; unique per world (case-insensitive). Set at charter placement (random default) or charter UI.
     */
    @Nullable
    @SerializedName("displayName")
    private String displayName;

    /**
     * Preferred building style for quest plot tokens (normalized marketplace/builtin style id). Null means not chosen
     * yet; grants fall back to core until set.
     */
    @Nullable
    @SerializedName("preferredBuildingStyleId")
    private String preferredBuildingStyleId;

    /**
     * Building cost difficulty for this town. Null or unset {@code difficultyChosen} uses Normal costs until the owner
     * picks at founding or via the journal.
     */
    @Nullable
    @SerializedName("difficulty")
    private TownDifficultySettings difficulty;

    /** Non-owner members: player UUID string -> {@link TownMemberRole} name. */
    @Nullable
    @SerializedName("memberRoles")
    private Map<String, String> memberRoles;

    /** Owner and members: player UUID string -> granular permissions (migrated from {@link #memberRoles}). */
    @Nullable
    @SerializedName("memberPermissions")
    private Map<String, TownMemberPermissions> memberPermissions;

    @SerializedName("pendingInvites")
    private List<TownPendingInvite> pendingInvites = new ArrayList<>();

    /**
     * Crafting output item ids (same strings as {@link com.hypixel.hytale.builtin.crafting.CraftingPlugin#learnRecipe})
     * unlocked for the whole town via quest rewards with {@code grantTo: town_members}. New members receive pending
     * entries until they are in-world.
     */
    @Nullable
    @SerializedName("townSharedCraftRecipeItemIds")
    private LinkedHashSet<String> townSharedCraftRecipeItemIds;

    /** Town-wide unlocked villager cosmetic ids (e.g. {@code FlowerCrown.Pink}). */
    @Nullable
    @SerializedName("unlockedVillagerCosmeticIds")
    private LinkedHashSet<String> unlockedVillagerCosmeticIds;

    /** Town-wide unlocked block palette ids (e.g. {@code walls_blue}). */
    @Nullable
    @SerializedName("unlockedBlockPaletteIds")
    private LinkedHashSet<String> unlockedBlockPaletteIds;

    /** Plot ids already paid the one-time gold return for retired built-in Jimmy/Jszza buildings. */
    @Nullable
    @SerializedName("reimbursedRetiredPlotIds")
    private LinkedHashSet<String> reimbursedRetiredPlotIds;

    /** Gold returned for retired buildings, shown to the owner once on join. */
    @SerializedName("pendingRetiredBuildingGoldNotice")
    private long pendingRetiredBuildingGoldNotice;

    /**
     * Per-resident cosmetic overrides: resident key ({@code role:...} / {@code character:...}) â†’ slot id â†’ cosmetic id.
     * Missing slot or {@code default} means use the villager's catalog look for that slot.
     */
    @Nullable
    @SerializedName("villagerCosmeticOverrides")
    private Map<String, Map<String, String>> villagerCosmeticOverrides;

    /**
     * Player UUID string â†’ recipe item ids to apply with {@code CraftingPlugin.learnRecipe} when that player next has
     * an entity in this world (offline at grant time, or new member after shared unlocks already exist).
     */
    @Nullable
    @SerializedName("pendingCraftRecipeUnlockByPlayerUuid")
    private Map<String, List<String>> pendingCraftRecipeUnlockByPlayerUuid;

    /**
     * Level-1 charter amendment: {@link CharterTaxPolicy#id()}; immutable once set.
     */
    @Nullable
    @SerializedName("charterTaxPolicy")
    private String charterTaxPolicy;

    /**
     * Level-2 specialization: {@link CharterSpecialization#id()}; immutable once set.
     */
    @Nullable
    @SerializedName("charterSpecialization")
    private String charterSpecialization;

    /**
     * Legacy/synced flag: morning tax bonus applies when {@link #founderMonumentCount} is positive. Kept for Gson
     * backward compatibility.
     */
    @SerializedName("founderMonumentActive")
    private boolean founderMonumentActive;

    /** Placed founder monument blocks in this town; bonus does not stack (tax uses {@link #isFounderMonumentActive()} only). */
    @SerializedName("founderMonumentCount")
    private int founderMonumentCount;

    /** Active timed feast id (see {@link com.hexvane.aetherhaven.feast.FeastCatalog}); null if none. */
    @Nullable
    @SerializedName("activeFeastKind")
    private String activeFeastKind;

    /** Exclusive end dawn epoch day for {@link #activeFeastKind} (tax / decay feasts). */
    @Nullable
    @SerializedName("activeFeastEndExclusiveDawnDay")
    private Long activeFeastEndExclusiveDawnDay;

    /** Exclusive end dawn day for Berrycircle Concord cooldown. */
    @Nullable
    @SerializedName("feastBerrycircleCooldownEndExclusiveDawnDay")
    private Long feastBerrycircleCooldownEndExclusiveDawnDay;

    @Nullable
    @SerializedName("feastGatherPoiId")
    private String feastGatherPoiId;

    @SerializedName("feastGatherDeadlineEpochMs")
    private long feastGatherDeadlineEpochMs;

    /** Players' own items a festival is holding (market stall goods, a gift on its way). Null when there are none. */
    @Nullable
    @SerializedName("festivalHeldItems")
    private com.hexvane.aetherhaven.festival.FestivalHeldItems festivalHeldItems;

    /** Festival currently running at this town's festival square, or null when the square is in its everyday state. */
    @Nullable
    @SerializedName("activeFestivalId")
    private String activeFestivalId;

    @Nullable
    @SerializedName("activeFestivalLayoutId")
    private String activeFestivalLayoutId;

    /** Festival square plot the running festival was pasted onto. */
    @Nullable
    @SerializedName("activeFestivalPlotId")
    private String activeFestivalPlotId;

    /** Game epoch minute at which the running festival closes; a restart past this point swaps the square back. */
    @SerializedName("activeFestivalEndEpochMinute")
    private long activeFestivalEndEpochMinute;

    /** Ephemeral villager spot POI ids registered for the running festival. */
    @Nullable
    @SerializedName("activeFestivalSpotPoiIds")
    private List<String> activeFestivalSpotPoiIds;

    /** Entity uuids of NPCs spawned for the running festival, despawned when it ends. */
    @Nullable
    @SerializedName("activeFestivalNpcEntityUuids")
    private List<String> activeFestivalNpcEntityUuids;

    /** The visiting merchant in town today: its definition id, entity uuid and when it leaves. */
    @Nullable
    @SerializedName("visitingMerchantId")
    private String visitingMerchantId;

    @Nullable
    @SerializedName("visitingMerchantEntityUuid")
    private String visitingMerchantEntityUuid;

    @SerializedName("visitingMerchantEndEpochMinute")
    private long visitingMerchantEndEpochMinute;

    /** Game epoch day of the last visit, so a merchant who has left does not come back the same day. */
    @SerializedName("visitingMerchantLastDay")
    private long visitingMerchantLastDay = Long.MIN_VALUE;

    /** Chosen festival look per base holiday id. Missing or blank means the original look. */
    @Nullable
    @SerializedName("selectedFestivalLookByBaseId")
    private Map<String, String> selectedFestivalLookByBaseId;

    /** Cumulative XP from completed quest board quests; town rank tier is derived from this. */
    @SerializedName("questBoardRankXp")
    private int questBoardRankXp;

    /** Last online dawn epoch day when unaccepted board slots were refreshed for this town. */
    @Nullable
    @SerializedName("questBoardLastRefreshOnlineDawnDay")
    private Long questBoardLastRefreshOnlineDawnDay;

    /** Up to three procedural quest board slot offers (see {@link com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord}). */
    @SerializedName("questBoardSlots")
    @Nullable
    private List<com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord> questBoardSlots;

    /** Remaining quest entry keys for shuffle bag board generation (roleId:entryId). */
    @SerializedName("questBoardDrawPool")
    @Nullable
    private List<String> questBoardDrawPool;

    /** Last dawn day a player completed a town quest board quest (player UUID string -> dawn day). Legacy; migrated on load. */
    @Nullable
    @SerializedName("playerQuestBoardLastCompleteDawnDayByUuid")
    private Map<String, Long> playerQuestBoardLastCompleteDawnDayByUuid;

    /** Last town quest board completion details per player. */
    @Nullable
    @SerializedName("playerQuestBoardLastCompleteByUuid")
    private Map<String, com.hexvane.aetherhaven.questboard.QuestBoardPlayerCompleteRecord> playerQuestBoardLastCompleteByUuid;

    /** Last dawn day a player failed or abandoned a town quest board quest (player UUID string -> dawn day). */
    @Nullable
    @SerializedName("playerQuestBoardLastFailDawnDayByUuid")
    private Map<String, Long> playerQuestBoardLastFailDawnDayByUuid;

    /** Last dawn epoch day when Cap'n Clive's prop shop inventory was rerolled for this town. */
    @Nullable
    @SerializedName("furnitureMerchantShopLastRerollEpochDay")
    private Long furnitureMerchantShopLastRerollEpochDay;

    /** Daily prop shop stock (up to six lines). */
    @SerializedName("furnitureMerchantShopSlots")
    @Nullable
    private List<com.hexvane.aetherhaven.propshop.FurnitureMerchantShopSlotRecord> furnitureMerchantShopSlots;

    /** Daily block palette shop stock (up to six lines). */
    @SerializedName("furnitureMerchantPaletteShopSlots")
    @Nullable
    private List<com.hexvane.aetherhaven.propshop.FurnitureMerchantPaletteShopSlotRecord>
        furnitureMerchantPaletteShopSlots;

    /**
     * Workplace plot production storage: key plot UUID string, value slot cursors + item amounts
     * (see {@link com.hexvane.aetherhaven.production.ProductionTickSystem}).
     */
    @Nullable
    @SerializedName("plotProductionByPlotId")
    private Map<String, PlotProductionState> plotProductionByPlotId;

    @SerializedName("warehouse")
    private com.hexvane.aetherhaven.warehouse.TownWarehouse warehouse;

    private com.hexvane.aetherhaven.clinic.TownClinic clinic;
    private com.hexvane.aetherhaven.crafter.PatternBook patternBook;
    public com.hexvane.aetherhaven.crafter.PatternBook getPatternBook() {
        if(patternBook==null)patternBook=new com.hexvane.aetherhaven.crafter.PatternBook();
        return patternBook;
    }
    /** The Crafter's book if this town has ever used it. Never creates one. */
    public com.hexvane.aetherhaven.crafter.PatternBook peekPatternBook() { return patternBook; }
    private com.hexvane.aetherhaven.hunter.TownHunts hunts;
    public com.hexvane.aetherhaven.hunter.TownHunts getHunts() {
        if(hunts==null)hunts=new com.hexvane.aetherhaven.hunter.TownHunts();
        return hunts;
    }

    // Addon data (hook H6): one small JSON object per addon namespace, saved inside towns.json. Kept untouched when no
    // installed addon reads it; empty objects are not written, so a town without any saves as it always did.
    @com.google.gson.annotations.JsonAdapter(TownAddonDataAdapter.class)
    private Map<String, com.google.gson.JsonObject> addonData;

    /**
     * This town's data for one addon, created empty on first use. Change it on the world thread, then save the town
     * with {@code TownManager.updateTown}. Keep it small: it is written with every save of the town.
     */
    @Nonnull
    public com.google.gson.JsonObject getAddonData(@Nonnull String namespace) {
        String ns = addonNamespace(namespace);
        if (addonData == null) addonData = new LinkedHashMap<>();
        return addonData.computeIfAbsent(ns, ignored -> new com.google.gson.JsonObject());
    }

    /** This town's data for one addon, or null when that addon has none. Never creates it. */
    @Nullable
    public com.google.gson.JsonObject peekAddonData(@Nonnull String namespace) {
        return addonData == null ? null : addonData.get(addonNamespace(namespace));
    }

    /** Drops every addon's data. The base calls this when the town is dissolved, after {@code town.dissolved}. */
    public void clearAddonData() {
        addonData = null;
    }

    @Nonnull
    private static String addonNamespace(@Nonnull String namespace) {
        String ns = namespace.trim();
        if (ns.isEmpty()) throw new IllegalArgumentException("An addon namespace must not be blank");
        return ns;
    }

    // 5.0 feature states. Older saves have none of these: the get methods create one on first use and the peek
    // methods never do.
    private com.hexvane.aetherhaven.museum.TownMuseum museum;
    public com.hexvane.aetherhaven.museum.TownMuseum getMuseum() {
        if (museum == null) museum = new com.hexvane.aetherhaven.museum.TownMuseum();
        return museum;
    }
    public com.hexvane.aetherhaven.museum.TownMuseum peekMuseum() { return museum; }
    private com.hexvane.aetherhaven.archaeology.TownArchaeology archaeology;
    public com.hexvane.aetherhaven.archaeology.TownArchaeology getArchaeology() {
        if (archaeology == null) archaeology = new com.hexvane.aetherhaven.archaeology.TownArchaeology();
        return archaeology;
    }
    public com.hexvane.aetherhaven.archaeology.TownArchaeology peekArchaeology() { return archaeology; }
    private com.hexvane.aetherhaven.critters.TownCritters critters;
    public com.hexvane.aetherhaven.critters.TownCritters getCritters() {
        if (critters == null) critters = new com.hexvane.aetherhaven.critters.TownCritters();
        return critters;
    }
    public com.hexvane.aetherhaven.critters.TownCritters peekCritters() { return critters; }
    private com.hexvane.aetherhaven.mail.TownMail mail;
    public com.hexvane.aetherhaven.mail.TownMail getMail() {
        if (mail == null) mail = new com.hexvane.aetherhaven.mail.TownMail();
        return mail;
    }
    public com.hexvane.aetherhaven.mail.TownMail peekMail() { return mail; }
    private com.hexvane.aetherhaven.lockpick.TownLockpicking lockpicking;
    public com.hexvane.aetherhaven.lockpick.TownLockpicking getLockpicking() {
        if (lockpicking == null) lockpicking = new com.hexvane.aetherhaven.lockpick.TownLockpicking();
        return lockpicking;
    }
    public com.hexvane.aetherhaven.lockpick.TownLockpicking peekLockpicking() { return lockpicking; }
    private com.hexvane.aetherhaven.lots.TownLots lots;
    public com.hexvane.aetherhaven.lots.TownLots getLots() {
        if (lots == null) lots = new com.hexvane.aetherhaven.lots.TownLots();
        return lots;
    }
    public com.hexvane.aetherhaven.lots.TownLots peekLots() { return lots; }
    private com.hexvane.aetherhaven.tenancy.TownShops shops;
    public com.hexvane.aetherhaven.tenancy.TownShops getShops() { if (shops == null) shops = new com.hexvane.aetherhaven.tenancy.TownShops(); return shops; }
    public com.hexvane.aetherhaven.tenancy.TownShops peekShops() { return shops; }
    private com.hexvane.aetherhaven.noticeboard.TownNoticeBoard noticeBoard;
    public com.hexvane.aetherhaven.noticeboard.TownNoticeBoard getNoticeBoard() {
        if (noticeBoard == null) noticeBoard = new com.hexvane.aetherhaven.noticeboard.TownNoticeBoard();
        return noticeBoard;
    }
    public com.hexvane.aetherhaven.noticeboard.TownNoticeBoard peekNoticeBoard() { return noticeBoard; }
    private com.hexvane.aetherhaven.projects.TownProjects projects;
    public com.hexvane.aetherhaven.projects.TownProjects getProjects() {
        if (projects == null) projects = new com.hexvane.aetherhaven.projects.TownProjects();
        return projects;
    }
    public com.hexvane.aetherhaven.projects.TownProjects peekProjects() { return projects; }
    private com.hexvane.aetherhaven.stables.TownStables stables;
    public com.hexvane.aetherhaven.stables.TownStables getStables() {
        if (stables == null) stables = new com.hexvane.aetherhaven.stables.TownStables();
        return stables;
    }
    public com.hexvane.aetherhaven.stables.TownStables peekStables() { return stables; }
    private com.hexvane.aetherhaven.trophies.TownTrophies trophies;
    public com.hexvane.aetherhaven.trophies.TownTrophies getTrophies() {
        if (trophies == null) trophies = new com.hexvane.aetherhaven.trophies.TownTrophies();
        return trophies;
    }
    public com.hexvane.aetherhaven.trophies.TownTrophies peekTrophies() { return trophies; }

    public com.hexvane.aetherhaven.clinic.TownClinic getClinic() {
        if (clinic == null) clinic = new com.hexvane.aetherhaven.clinic.TownClinic();
        return clinic;
    }

    public com.hexvane.aetherhaven.warehouse.TownWarehouse getWarehouse() {
        if (warehouse == null) warehouse = new com.hexvane.aetherhaven.warehouse.TownWarehouse();
        return warehouse;
    }

    /** Restaurant plot upgrade tiers: key plot UUID string. */
    @Nullable
    @SerializedName("plotRestaurantByPlotId")
    private Map<String, PlotRestaurantState> plotRestaurantByPlotId;

    /**
     * Per player Gaia's Draught shared progression (charges, capacity, heal tier). Key: player UUID string.
     */
    @Nullable
    @SerializedName("playerGaiaDraughtByPlayerUuid")
    private Map<String, GaiaDraughtState> playerGaiaDraughtByPlayerUuid;

    /**
     * Kill counts for {@code entity_kills} objectives. Outer: quest id, inner: objective id, value: current kills.
     */
    @Nullable
    @SerializedName("questKillProgress")
    private Map<String, Map<String, Integer>> questKillProgress;

    /** The owner of the public works holder: nobody. */
    public static final UUID PUBLIC_WORKS_OWNER = new UUID(0L, 0L);

    /** Set on the one record per world that holds bridges for everyone: see {@link TownManager#publicWorks()}. */
    @Nullable
    @SerializedName("publicWorks")
    private Boolean publicWorks;

    public boolean isPublicWorks() {
        return Boolean.TRUE.equals(publicWorks);
    }

    void markPublicWorks() {
        this.publicWorks = Boolean.TRUE;
    }

    public TownRecord() {}

    public TownRecord(
        @Nonnull UUID townId,
        @Nonnull UUID ownerUuid,
        @Nonnull String worldName,
        int charterX,
        int charterY,
        int charterZ,
        int tier,
        int territoryChunkRadius,
        long createdTimeEpochMs
    ) {
        this.townId = townId.toString();
        this.ownerUuid = ownerUuid.toString();
        this.worldName = worldName;
        this.charterX = charterX;
        this.charterY = charterY;
        this.charterZ = charterZ;
        this.tier = tier;
        this.territoryChunkRadius = territoryChunkRadius;
        this.createdTimeEpochMs = createdTimeEpochMs;
    }

    /** Convert legacy {@code plotFootprints} entries into {@link PlotInstance} rows (COMPLETE, synthetic id). */
    public void migrateLegacyPlotFootprintsIfNeeded() {
        List<PlotFootprintRecord> legacy = plotFootprints;
        if (legacy == null || legacy.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (PlotFootprintRecord fp : legacy) {
            PlotInstance pi = new PlotInstance(
                UUID.randomUUID(),
                "legacy_migrated",
                PlotInstanceState.COMPLETE,
                fp,
                charterX,
                charterY,
                charterZ,
                now
            );
            getPlotInstances().add(pi);
        }
        LOGGER.atInfo().log("Migrated %s legacy plot footprints for town %s", legacy.size(), townId);
        plotFootprints = null;
    }

    public void migrateInnFieldsIfNeeded() {
        if (!retiredWorkplacesMigrated) {
            if (apprenticeWorkplaces != null) apprenticeWorkplaces.retireCultivation(getWarehouse());
            retiredWorkplacesMigrated = true;
        }
        if (innPoolNpcIds == null) {
            innPoolNpcIds = new ArrayList<>();
        }
        if (innLockedEntityUuids == null) {
            innLockedEntityUuids = new ArrayList<>();
        }
        if (innPoolLastMorningGameDate == null && innPoolLastRefreshGameTime != null && !innPoolLastRefreshGameTime.isBlank()) {
            try {
                Instant inst = Instant.parse(innPoolLastRefreshGameTime.trim());
                innPoolLastMorningGameDate = inst.atZone(ZoneOffset.UTC).toLocalDate().toString();
            } catch (Exception ignored) {
            }
        }
        if (innPoolLastMorningEpochDay == null && innPoolLastMorningGameDate != null && !innPoolLastMorningGameDate.isBlank()) {
            try {
                innPoolLastMorningEpochDay = LocalDate.parse(innPoolLastMorningGameDate.trim()).toEpochDay();
            } catch (Exception ignored) {
            }
        }
        if (innVisitorPoolExcludedRoleIds == null) {
            innVisitorPoolExcludedRoleIds = new LinkedHashSet<>();
        }
        if (residentNpcRecords == null) {
            residentNpcRecords = new ArrayList<>();
        }
        if (residentLastKnownPositions == null) {
            residentLastKnownPositions = new ArrayList<>();
        }
        migrateVillagerGiftLogIfNeeded();
        migrateVillagerReputationIfNeeded();
        migrateTownSocialFieldsIfNeeded();
        migrateFounderMonumentCountIfNeeded();
        migrateFeastFieldsIfNeeded();
        migratePlotProductionIfNeeded();
        migrateSharedRecipeUnlockFieldsIfNeeded();
        migrateVillagerCosmeticFieldsIfNeeded();
        migrateBlockPaletteFieldsIfNeeded();
        migrateQuestBoardFieldsIfNeeded();
    }

    private void migrateVillagerCosmeticFieldsIfNeeded() {
        if (unlockedVillagerCosmeticIds == null) {
            unlockedVillagerCosmeticIds = new LinkedHashSet<>();
        }
        if (villagerCosmeticOverrides == null) {
            villagerCosmeticOverrides = new LinkedHashMap<>();
        }
    }

    private void migrateBlockPaletteFieldsIfNeeded() {
        if (unlockedBlockPaletteIds == null) {
            unlockedBlockPaletteIds = new LinkedHashSet<>();
        }
    }

    private void migrateQuestBoardFieldsIfNeeded() {
        if (questBoardRankXp < 0) {
            questBoardRankXp = 0;
        }
        if (questBoardSlots == null) {
            questBoardSlots = new ArrayList<>();
        }
        if (questBoardDrawPool == null) {
            questBoardDrawPool = new ArrayList<>();
        }
    }

    private void migrateSharedRecipeUnlockFieldsIfNeeded() {
        if (townSharedCraftRecipeItemIds == null) {
            townSharedCraftRecipeItemIds = new LinkedHashSet<>();
        }
        if (pendingCraftRecipeUnlockByPlayerUuid == null) {
            pendingCraftRecipeUnlockByPlayerUuid = new LinkedHashMap<>();
        }
    }

    private void migrateFeastFieldsIfNeeded() {
        if (feastGatherDeadlineEpochMs < 0L) {
            feastGatherDeadlineEpochMs = 0L;
        }
    }

    public void migratePlotProductionIfNeeded() {
        if (plotProductionByPlotId == null) {
            plotProductionByPlotId = new LinkedHashMap<>();
            return;
        }
        for (PlotProductionState s : plotProductionByPlotId.values()) {
            if (s != null) {
                s.migrateIfNeeded();
            }
        }
    }

    /**
     * Clamps workplace production amounts to each plot construction's per-output {@code maxStorage} from the catalog.
     *
     * @return true if any amount was reduced
     */
    public boolean clampPlotProductionToCatalog(
        @Nonnull ProductionCatalog catalog,
        @Nonnull WorkplaceUnlockCatalog unlockCatalog,
        @Nonnull ConstructionCatalog constructionCatalog
    ) {
        migratePlotProductionIfNeeded();
        if (plotProductionByPlotId == null || plotProductionByPlotId.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (Map.Entry<String, PlotProductionState> row : plotProductionByPlotId.entrySet()) {
            PlotProductionState s = row.getValue();
            if (s == null) {
                continue;
            }
            UUID plotId;
            try {
                plotId = UUID.fromString(row.getKey());
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            PlotInstance plot = findPlotById(plotId);
            if (plot == null) {
                continue;
            }
            String cid = constructionCatalog.resolveGameplayConstructionId(plot.getConstructionId());
            if (!ProductionCatalog.isProductionWorkplaceConstruction(cid)) {
                continue;
            }
            ProductionCatalog.Entry centry = ProductionEffectiveCatalog.effective(catalog, unlockCatalog, cid, s);
            if (centry == null) {
                continue;
            }
            if (s.clampAmountsToCatalogEntry(centry, WorkplaceProductionUpgrades.capacityMultiplier(s))) {
                changed = true;
            }
        }
        return changed;
    }

    @Nonnull
    public PlotProductionState getOrCreatePlotProduction(@Nonnull UUID plotId) {
        migratePlotProductionIfNeeded();
        return plotProductionByPlotId.computeIfAbsent(plotId.toString(), k -> PlotProductionState.empty());
    }

    /** Read-only lookup for layout checks. Does not create production rows for unrelated plots. */
    @Nullable
    public PlotProductionState peekPlotProduction(@Nonnull UUID plotId) {
        return plotProductionByPlotId == null ? null : plotProductionByPlotId.get(plotId.toString());
    }

    private void migratePlotRestaurantIfNeeded() {
        if (plotRestaurantByPlotId == null) {
            plotRestaurantByPlotId = new LinkedHashMap<>();
        }
        for (PlotRestaurantState s : plotRestaurantByPlotId.values()) {
            if (s != null) {
                s.migrateIfNeeded();
            }
        }
    }

    @Nonnull
    public PlotRestaurantState getOrCreatePlotRestaurant(@Nonnull UUID plotId) {
        migratePlotRestaurantIfNeeded();
        return plotRestaurantByPlotId.computeIfAbsent(plotId.toString(), k -> PlotRestaurantState.empty());
    }

    /** Read only: never creates an entry, so population checks cannot change the saved town. */
    @Nullable
    public PlotRestaurantState peekPlotRestaurant(@Nonnull UUID plotId) {
        return plotRestaurantByPlotId == null ? null : plotRestaurantByPlotId.get(plotId.toString());
    }

    @Nonnull
    private Map<String, GaiaDraughtState> gaiaDraughtMap() {
        if (playerGaiaDraughtByPlayerUuid == null) {
            playerGaiaDraughtByPlayerUuid = new LinkedHashMap<>();
        }
        return playerGaiaDraughtByPlayerUuid;
    }

    @Nonnull
    public GaiaDraughtState getOrCreateGaiaDraughtState(@Nonnull UUID playerUuid) {
        String k = playerUuid.toString();
        GaiaDraughtState s = gaiaDraughtMap().computeIfAbsent(k, x -> GaiaDraughtState.createFresh());
        s.ensureLegacyMigrated();
        return s;
    }

    @Nullable
    public GaiaDraughtState findGaiaDraughtState(@Nonnull UUID playerUuid) {
        if (playerGaiaDraughtByPlayerUuid == null) {
            return null;
        }
        GaiaDraughtState s = playerGaiaDraughtByPlayerUuid.get(playerUuid.toString());
        if (s != null) {
            s.ensureLegacyMigrated();
        }
        return s;
    }

    @Nonnull
    private Map<String, Map<String, Integer>> questKillMap() {
        if (questKillProgress == null) {
            questKillProgress = new LinkedHashMap<>();
        }
        return questKillProgress;
    }

    /** Initializes kill counters for {@code entity_kills} objectives to zero. */
    public void initQuestKillProgress(@Nonnull String questId, @Nonnull List<String> entityKillObjectiveIds) {
        if (entityKillObjectiveIds.isEmpty()) {
            return;
        }
        Map<String, Integer> m = questKillMap().computeIfAbsent(questId.trim(), k -> new LinkedHashMap<>());
        for (String oid : entityKillObjectiveIds) {
            if (oid != null && !oid.isBlank()) {
                m.putIfAbsent(oid.trim(), 0);
            }
        }
    }

    public int getQuestKillCount(@Nonnull String questId, @Nonnull String objectiveId) {
        if (questKillProgress == null) {
            return 0;
        }
        Map<String, Integer> m = questKillProgress.get(questId.trim());
        if (m == null) {
            return 0;
        }
        Integer v = m.get(objectiveId.trim());
        return v != null ? v : 0;
    }

    public void setQuestKillCount(@Nonnull String questId, @Nonnull String objectiveId, int count) {
        Map<String, Integer> m = questKillMap().computeIfAbsent(questId.trim(), k -> new LinkedHashMap<>());
        m.put(objectiveId.trim(), Math.max(0, count));
    }

    public void clearQuestKillProgress(@Nonnull String questId) {
        if (questKillProgress != null) {
            questKillProgress.remove(questId.trim());
        }
    }

    /** Reconciles {@link #founderMonumentCount} with legacy {@link #founderMonumentActive} from older saves. */
    public void migrateFounderMonumentCountIfNeeded() {
        if (founderMonumentCount < 0) {
            founderMonumentCount = 0;
        }
        if (founderMonumentCount > 0) {
            founderMonumentActive = true;
            return;
        }
        if (founderMonumentActive) {
            founderMonumentCount = 1;
        }
        founderMonumentActive = founderMonumentCount > 0;
    }

    public void migrateTownSocialFieldsIfNeeded() {
        if (displayName == null || displayName.isBlank()) {
            String hex = townId != null ? townId.replace("-", "") : "town";
            String suffix = hex.length() >= 4 ? hex.substring(0, 4) : hex;
            displayName = "Town " + suffix;
        }
        if (memberRoles == null) {
            memberRoles = new LinkedHashMap<>();
        }
        if (memberPermissions == null) {
            memberPermissions = new LinkedHashMap<>();
        }
        migrateMemberPermissionsFromLegacyRolesIfNeeded();
        if (pendingInvites == null) {
            pendingInvites = new ArrayList<>();
        }
    }

    /** Seeds {@link #memberPermissions} from legacy {@link #memberRoles} once per member. */
    private void migrateMemberPermissionsFromLegacyRolesIfNeeded() {
        if (memberPermissions == null) {
            memberPermissions = new LinkedHashMap<>();
        }
        for (Map.Entry<String, String> e : memberRoles.entrySet()) {
            if (!memberPermissions.containsKey(e.getKey())) {
                memberPermissions.put(e.getKey(), TownMemberPermissions.fromRole(TownMemberRole.fromSerialized(e.getValue())));
            }
        }
    }

    @Nonnull
    private Map<String, TownMemberPermissions> getMemberPermissionsMap() {
        migrateTownSocialFieldsIfNeeded();
        return memberPermissions;
    }

    public void migrateVillagerGiftLogIfNeeded() {
        if (villagerGiftLogByRoleId == null) {
            villagerGiftLogByRoleId = new LinkedHashMap<>();
        }
    }

    public void migrateVillagerReputationIfNeeded() {
        if (playerVillagerReputation == null) {
            playerVillagerReputation = new LinkedHashMap<>();
            return;
        }
        for (Map<String, VillagerReputationEntry> inner : playerVillagerReputation.values()) {
            if (inner == null) {
                continue;
            }
            for (VillagerReputationEntry e : inner.values()) {
                if (e != null) {
                    e.migrateIfNeeded();
                }
            }
        }
    }

    @Nonnull
    public Map<String, Map<String, VillagerReputationEntry>> getPlayerVillagerReputation() {
        if (playerVillagerReputation == null) {
            playerVillagerReputation = new LinkedHashMap<>();
        }
        return playerVillagerReputation;
    }

    @Nonnull
    public Map<String, List<VillagerGiftLogEntry>> getVillagerGiftLogByRoleId() {
        migrateVillagerGiftLogIfNeeded();
        return villagerGiftLogByRoleId;
    }

    /** @param npcRoleId {@link com.hypixel.hytale.server.npc.components.NPCComponent#getRoleName} */
    public void appendVillagerGiftLog(@Nonnull String npcRoleId, @Nonnull VillagerGiftLogEntry entry) {
        migrateVillagerGiftLogIfNeeded();
        String k = npcRoleId.trim();
        if (k.isEmpty() || villagerGiftLogByRoleId == null) {
            return;
        }
        List<VillagerGiftLogEntry> list = villagerGiftLogByRoleId.computeIfAbsent(k, x -> new ArrayList<>());
        list.add(entry);
        int cap = 500;
        while (list.size() > cap) {
            list.remove(0);
        }
    }

    @Nonnull
    public List<TownLogEntry> getTownLog() {
        migrateTownLogIfNeeded();
        return townLog;
    }

    public void migrateTownLogIfNeeded() {
        if (townLog == null) {
            townLog = new ArrayList<>();
        }
    }

    public void appendTownLog(@Nonnull TownLogEntry entry) {
        migrateTownLogIfNeeded();
        if (townLog == null) {
            return;
        }
        townLog.add(entry);
        int cap = 200;
        while (townLog.size() > cap) {
            townLog.remove(0);
        }
    }

    public void clearTownLog() {
        migrateTownLogIfNeeded();
        if (townLog != null) {
            townLog.clear();
        }
    }

    @Nonnull
    public List<ResidentNpcRecord> getResidentNpcRecords() {
        if (residentNpcRecords == null) {
            residentNpcRecords = new ArrayList<>();
        }
        return residentNpcRecords;
    }

    /** Marks {@code oldUuid} as replaced so a later chunk load can despawn the stale copy. */
    public void markEntityUuidSuperseded(@Nonnull UUID oldUuid) {
        if (oldUuid.getLeastSignificantBits() == 0L && oldUuid.getMostSignificantBits() == 0L) {
            return;
        }
        if (supersededEntityUuids == null) {
            supersededEntityUuids = new LinkedHashSet<>();
        }
        String key = oldUuid.toString();
        supersededEntityUuids.remove(key);
        supersededEntityUuids.add(key);
        while (supersededEntityUuids.size() > 64) {
            var it = supersededEntityUuids.iterator();
            it.next();
            it.remove();
        }
    }

    public boolean isEntityUuidSuperseded(@Nonnull UUID entityUuid) {
        return supersededEntityUuids != null && supersededEntityUuids.contains(entityUuid.toString());
    }

    /**
     * The town's outposts (design 9.1): the ownership record of every claimed landmark. Null, and absent from the
     * save, while the town has none. Outpost land is never part of {@link #claimedTerritoryChunks}.
     */
    @Nullable
    @SerializedName("outposts")
    private List<com.hexvane.aetherhaven.outpost.OutpostRecord> outposts;

    /** The town's outposts, or null when it has none. Never creates the list; the territory lookups read this. */
    @Nullable
    public List<com.hexvane.aetherhaven.outpost.OutpostRecord> peekOutposts() {
        return outposts == null || outposts.isEmpty() ? null : outposts;
    }

    /** Adds an outpost. World thread; save the town afterwards. */
    public void addOutpost(@Nonnull com.hexvane.aetherhaven.outpost.OutpostRecord outpost) {
        if (outposts == null) {
            outposts = new ArrayList<>();
        }
        outposts.add(outpost);
    }

    /** Removes the outpost with this id and drops the list when it empties, so a town with none saves no field. */
    public boolean removeOutpost(@Nonnull String outpostId) {
        if (outposts == null) {
            return false;
        }
        boolean removed = outposts.removeIf(o -> o == null || outpostId.equals(o.id()));
        if (outposts.isEmpty()) {
            outposts = null;
        }
        return removed;
    }

    /** The saved postings, or null when no NPC of this town has ever been posted. Never creates the map. */
    @Nullable
    public Map<String, com.hexvane.aetherhaven.posting.NpcPosting> getPostingsOrNull() {
        return postings;
    }

    /** The saved postings, created on first use. Only call when about to write one. */
    @Nonnull
    public Map<String, com.hexvane.aetherhaven.posting.NpcPosting> getOrCreatePostings() {
        if (postings == null) {
            postings = new java.util.LinkedHashMap<>();
        }
        return postings;
    }

    /** This NPC's posting, matched without regard to case, or null. */
    @Nullable
    public com.hexvane.aetherhaven.posting.NpcPosting findPosting(@Nonnull String npcKey) {
        if (postings == null || postings.isEmpty()) {
            return null;
        }
        com.hexvane.aetherhaven.posting.NpcPosting exact = postings.get(npcKey);
        if (exact != null) {
            return exact;
        }
        String wanted = com.hexvane.aetherhaven.posting.Postings.normalizeKey(npcKey);
        for (com.hexvane.aetherhaven.posting.NpcPosting p : postings.values()) {
            if (p != null && wanted.equals(com.hexvane.aetherhaven.posting.Postings.normalizeKey(p.getNpcKey()))) {
                return p;
            }
        }
        return null;
    }

    @Nonnull
    public List<ResidentLastKnownPosition> getResidentLastKnownPositions() {
        if (residentLastKnownPositions == null) {
            residentLastKnownPositions = new ArrayList<>();
        }
        return residentLastKnownPositions;
    }

    @Nullable
    public ResidentLastKnownPosition findLastKnownPosition(@Nonnull UUID entityUuid) {
        for (ResidentLastKnownPosition row : getResidentLastKnownPositions()) {
            if (entityUuid.equals(row.getEntityUuid())) {
                return row;
            }
        }
        return null;
    }

    /**
     * Every NPC entity UUID persisted by this town. Used for dissolution cleanup, building relocation, telemetry, and
     * protecting town NPCs when stripping prefab volumes.
     */
    public void collectTrackedNpcEntityUuids(@Nonnull Set<UUID> out) {
        UUID nil = new UUID(0L, 0L);
        if (getElderEntityUuid() != null && !nil.equals(getElderEntityUuid())) {
            out.add(getElderEntityUuid());
        }
        if (getInnkeeperEntityUuid() != null && !nil.equals(getInnkeeperEntityUuid())) {
            out.add(getInnkeeperEntityUuid());
        }
        for (String s : getInnPoolNpcIds()) {
            addTrackedNpcUuid(out, s, nil);
        }
        for (String s : getInnLockedEntityUuids()) {
            addTrackedNpcUuid(out, s, nil);
        }
        UUID guildMasterUuid = getGuildMasterEntityUuid();
        if (guildMasterUuid != null && !nil.equals(guildMasterUuid)) {
            out.add(guildMasterUuid);
        }
        for (String s : getGuildHallAdventurerNpcIds()) {
            addTrackedNpcUuid(out, s, nil);
        }
        // Include the slot-map keys as a fallback for partially inconsistent legacy saves.
        for (String s : getGuildHallAdventurerSlotByNpcId().keySet()) {
            addTrackedNpcUuid(out, s, nil);
        }
        for (HiredGuardRecord guard : getHiredGuardRecords()) {
            UUID u = guard != null ? guard.getEntityUuid() : null;
            if (u != null && !nil.equals(u)) {
                out.add(u);
            }
        }
        for (com.hexvane.aetherhaven.tourist.TouristRecord tourist : getTouristRecords()) {
            UUID u = tourist != null ? tourist.getEntityUuid() : null;
            if (u != null && !nil.equals(u)) {
                out.add(u);
            }
        }
        for (ResidentNpcRecord r : getResidentNpcRecords()) {
            UUID u = r.getLastEntityUuid();
            if (!nil.equals(u)) {
                out.add(u);
            }
        }
        for (PlotInstance p : getPlotInstances()) {
            for (UUID h : p.getHomeResidentEntityUuids()) {
                if (!nil.equals(h)) {
                    out.add(h);
                }
            }
        }
    }

    private static void addTrackedNpcUuid(@Nonnull Set<UUID> out, @Nullable String raw, @Nonnull UUID nil) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            UUID u = UUID.fromString(raw.trim());
            if (!nil.equals(u)) {
                out.add(u);
            }
        } catch (IllegalArgumentException ignored) {
        }
    }

    @Nonnull
    public Set<String> getInnVisitorPoolExcludedRoleIds() {
        if (innVisitorPoolExcludedRoleIds == null) {
            innVisitorPoolExcludedRoleIds = new LinkedHashSet<>();
        }
        return innVisitorPoolExcludedRoleIds;
    }

    public void addInnVisitorPoolExcludedRoleId(@Nonnull String roleId) {
        if (roleId.isBlank()) {
            return;
        }
        getInnVisitorPoolExcludedRoleIds().add(roleId.trim());
    }

    public void removeInnVisitorPoolExcludedRoleId(@Nonnull String roleId) {
        if (roleId.isBlank()) {
            return;
        }
        getInnVisitorPoolExcludedRoleIds().remove(roleId.trim());
    }

    @Nonnull
    public UUID getTownId() {
        return UUID.fromString(townId);
    }

    /** The town id for an event, or null on a record that has none yet (fixtures). */
    @Nullable
    private UUID eventTownId() {
        try {
            return townId == null ? null : UUID.fromString(townId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void setTownId(@Nonnull UUID id) {
        this.townId = id.toString();
    }

    public boolean hasOwner() {
        return getOwnerUuid() != null;
    }

    public boolean isOwner(@Nonnull UUID playerUuid) {
        UUID owner = getOwnerUuid();
        return owner != null && owner.equals(playerUuid);
    }

    /**
     * Town owner, or {@code null} when the town has been fully given up.
     */
    @Nullable
    public UUID getOwnerUuid() {
        if (ownerUuid == null || ownerUuid.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(ownerUuid);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void setOwner(@Nonnull UUID ownerUuid, @Nullable String username) {
        this.ownerUuid = ownerUuid.toString();
        setOwnerUsername(username);
    }

    public void clearOwner() {
        this.ownerUuid = null;
        this.ownerUsername = null;
    }

    @Nullable
    public String getOwnerUsername() {
        return ownerUsername;
    }

    public void setOwnerUsername(@Nullable String ownerUsername) {
        if (ownerUsername == null || ownerUsername.isBlank()) {
            this.ownerUsername = null;
        } else {
            this.ownerUsername = ownerUsername.trim();
        }
    }

    @Nonnull
    public String getWorldName() {
        return worldName != null ? worldName : "";
    }

    public int getCharterX() {
        return charterX;
    }

    public int getCharterY() {
        return charterY;
    }

    public int getCharterZ() {
        return charterZ;
    }

    /** Updates the charter block position (used when relocating the physical charter in-world). */
    public void setCharterPosition(int x, int y, int z) {
        this.charterX = x;
        this.charterY = y;
        this.charterZ = z;
    }

    public int getTier() {
        return tier;
    }

    public void setTier(int tier) {
        this.tier = tier;
    }

    public int getTerritoryChunkRadius() {
        return territoryChunkRadius;
    }

    public void setTerritoryChunkRadius(int territoryChunkRadius) {
        this.territoryChunkRadius = territoryChunkRadius;
    }

    @Nonnull
    public List<ClaimedTerritoryChunkRecord> getClaimedTerritoryChunks() {
        if (claimedTerritoryChunks == null) {
            claimedTerritoryChunks = new ArrayList<>();
        }
        return claimedTerritoryChunks;
    }

    @Nonnull
    List<ClaimedTerritoryChunkRecord> getClaimedTerritoryChunksMutable() {
        return getClaimedTerritoryChunks();
    }

    public void migrateTerritoryClaimsIfNeeded() {
        TownTerritoryClaims.migrateIfNeeded(this);
    }

    public long getCreatedTimeEpochMs() {
        return createdTimeEpochMs;
    }

    public boolean isElderSpawned() {
        return elderSpawned;
    }

    public void setElderSpawned(boolean elderSpawned) {
        this.elderSpawned = elderSpawned;
    }

    @Nullable
    public UUID getElderEntityUuid() {
        return elderEntityUuid != null && !elderEntityUuid.isEmpty() ? UUID.fromString(elderEntityUuid) : null;
    }

    public void setElderEntityUuid(@Nullable UUID uuid) {
        this.elderEntityUuid = uuid != null ? uuid.toString() : null;
    }

    public boolean isInnActive() {
        return innActive;
    }

    public void setInnActive(boolean innActive) {
        this.innActive = innActive;
    }

    @Nullable
    public UUID getInnkeeperEntityUuid() {
        return innkeeperEntityUuid != null && !innkeeperEntityUuid.isEmpty() ? UUID.fromString(innkeeperEntityUuid) : null;
    }

    public void setInnkeeperEntityUuid(@Nullable UUID uuid) {
        this.innkeeperEntityUuid = uuid != null ? uuid.toString() : null;
    }

    @Nonnull
    public List<String> getInnPoolNpcIds() {
        if (innPoolNpcIds == null) {
            innPoolNpcIds = new ArrayList<>();
        }
        return innPoolNpcIds;
    }

    @Nonnull
    public List<String> getInnLockedEntityUuids() {
        if (innLockedEntityUuids == null) {
            innLockedEntityUuids = new ArrayList<>();
        }
        return innLockedEntityUuids;
    }

    public boolean isInnVisitorLocked(@Nonnull UUID entityUuid) {
        String s = entityUuid.toString();
        for (String x : getInnLockedEntityUuids()) {
            if (s.equalsIgnoreCase(x)) {
                return true;
            }
        }
        return false;
    }

    public void addInnLockedEntity(@Nonnull UUID entityUuid) {
        String s = entityUuid.toString();
        for (String x : getInnLockedEntityUuids()) {
            if (s.equalsIgnoreCase(x)) {
                return;
            }
        }
        getInnLockedEntityUuids().add(s);
    }

    public void removeInnLockedEntity(@Nonnull UUID entityUuid) {
        String s = entityUuid.toString();
        getInnLockedEntityUuids().removeIf(x -> s.equalsIgnoreCase(x));
    }

    @Nullable
    public Instant getInnPoolLastRefreshGameTime() {
        String t = innPoolLastRefreshGameTime;
        if (t == null || t.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(t.trim());
        } catch (Exception e) {
            return null;
        }
    }

    public void setInnPoolLastRefreshGameTime(@Nullable Instant gameTime) {
        this.innPoolLastRefreshGameTime = gameTime != null ? gameTime.toString() : null;
    }

    @Nullable
    public String getInnPoolLastMorningGameDate() {
        String s = innPoolLastMorningGameDate;
        return s != null && !s.isBlank() ? s.trim() : null;
    }

    public void setInnPoolLastMorningGameDate(@Nullable String dateIsoUtc) {
        this.innPoolLastMorningGameDate = dateIsoUtc != null && !dateIsoUtc.isBlank() ? dateIsoUtc.trim() : null;
    }

    @Nullable
    public Long getInnPoolLastMorningEpochDay() {
        return innPoolLastMorningEpochDay;
    }

    public void setInnPoolLastMorningEpochDay(@Nullable Long epochDay) {
        this.innPoolLastMorningEpochDay = epochDay;
    }

    @Nullable
    public Long getInnPoolLastFillEpochDay() {
        return innPoolLastFillEpochDay;
    }

    public void setInnPoolLastFillEpochDay(@Nullable Long epochDay) {
        this.innPoolLastFillEpochDay = epochDay;
    }

    @Nullable
    public UUID getGuildMasterEntityUuid() {
        return guildMasterEntityUuid != null && !guildMasterEntityUuid.isBlank() ? UUID.fromString(guildMasterEntityUuid) : null;
    }

    public void setGuildMasterEntityUuid(@Nullable UUID uuid) {
        this.guildMasterEntityUuid = uuid != null ? uuid.toString() : null;
    }

    public boolean isGuildHallActive() {
        return guildHallActive;
    }

    public void setGuildHallActive(boolean guildHallActive) {
        this.guildHallActive = guildHallActive;
    }

    @Nonnull
    public List<String> getGuildHallAdventurerNpcIds() {
        if (guildHallAdventurerNpcIds == null) {
            guildHallAdventurerNpcIds = new ArrayList<>();
        }
        return guildHallAdventurerNpcIds;
    }

    @Nullable
    public Long getGuildHallLastMorningEpochDay() {
        return guildHallLastMorningEpochDay;
    }

    public void setGuildHallLastMorningEpochDay(@Nullable Long epochDay) {
        this.guildHallLastMorningEpochDay = epochDay;
    }

    @Nonnull
    public List<Integer> getGuildHallAdventurerFilledSlots() {
        if (guildHallAdventurerFilledSlots == null) {
            guildHallAdventurerFilledSlots = new ArrayList<>();
        }
        return guildHallAdventurerFilledSlots;
    }

    @Nonnull
    public Map<String, Integer> getGuildHallAdventurerSlotByNpcId() {
        if (guildHallAdventurerSlotByNpcId == null) {
            guildHallAdventurerSlotByNpcId = new LinkedHashMap<>();
        }
        return guildHallAdventurerSlotByNpcId;
    }

    @Nonnull
    public List<HiredGuardRecord> getHiredGuardRecords() {
        if (hiredGuardRecords == null) {
            hiredGuardRecords = new ArrayList<>();
        }
        return hiredGuardRecords;
    }

    @Nonnull
    public List<com.hexvane.aetherhaven.tourist.TouristRecord> getTouristRecords() {
        if (touristRecords == null) {
            touristRecords = new ArrayList<>();
        }
        return touristRecords;
    }

    /** True when other players may teleport to this town through the visitor portal network. */
    public boolean isAllowVisitorPortalTravel() {
        return allowVisitorPortalTravel == null || allowVisitorPortalTravel;
    }

    public void setAllowVisitorPortalTravel(boolean allowVisitorPortalTravel) {
        this.allowVisitorPortalTravel = allowVisitorPortalTravel;
    }

    /** True when only town members may see and use this town in the visitor portal travel list. */
    public boolean isVisitorPortalMembersOnly() {
        return visitorPortalMembersOnly != null && visitorPortalMembersOnly;
    }

    public void setVisitorPortalMembersOnly(boolean visitorPortalMembersOnly) {
        this.visitorPortalMembersOnly = visitorPortalMembersOnly;
    }

    /** True when this town's claim blocks break attempts for players without permission. */
    public boolean isTerritoryBreakProtectionEnabled() {
        return territoryBreakProtection == null || territoryBreakProtection;
    }

    public void setTerritoryBreakProtectionEnabled(boolean territoryBreakProtection) {
        this.territoryBreakProtection = territoryBreakProtection;
    }

    /** True when this town's claim blocks using containers, doors, and other interactive blocks. */
    public boolean isTerritoryUseProtectionEnabled() {
        return territoryUseProtection == null || territoryUseProtection;
    }

    public void setTerritoryUseProtectionEnabled(boolean territoryUseProtection) {
        this.territoryUseProtection = territoryUseProtection;
    }

    @Nullable
    public String getVisitorPortalNetworkColor() {
        return visitorPortalNetworkColor;
    }

    public void setVisitorPortalNetworkColor(@Nullable String visitorPortalNetworkColor) {
        this.visitorPortalNetworkColor = visitorPortalNetworkColor;
    }

    public long getTouristSpawnPlannedDayEpochDay() {
        return touristSpawnPlannedDayEpochDay;
    }

    public void setTouristSpawnPlannedDayEpochDay(long touristSpawnPlannedDayEpochDay) {
        this.touristSpawnPlannedDayEpochDay = touristSpawnPlannedDayEpochDay;
    }

    @Nonnull
    public List<Long> getTouristPlannedSpawnEpochMinutes() {
        if (touristPlannedSpawnEpochMinutes == null) {
            touristPlannedSpawnEpochMinutes = new ArrayList<>();
        }
        return touristPlannedSpawnEpochMinutes;
    }

    @Nonnull
    public List<Long> getTouristExecutedSpawnEpochMinutes() {
        if (touristExecutedSpawnEpochMinutes == null) {
            touristExecutedSpawnEpochMinutes = new ArrayList<>();
        }
        return touristExecutedSpawnEpochMinutes;
    }

    public void clearTouristDailySpawnPlan() {
        getTouristPlannedSpawnEpochMinutes().clear();
        getTouristExecutedSpawnEpochMinutes().clear();
    }

    private void migrateLegacyGuardHouseQuestTarget() {
        if (guardHouseQuestTargetEntityUuid == null || guardHouseQuestTargetEntityUuid.isBlank()) {
            return;
        }
        if (questTargetEntityUuidByQuestId == null) {
            questTargetEntityUuidByQuestId = new LinkedHashMap<>();
        }
        String qid = com.hexvane.aetherhaven.AetherhavenConstants.QUEST_HOUSE_GUARD;
        questTargetEntityUuidByQuestId.putIfAbsent(qid, guardHouseQuestTargetEntityUuid.trim());
    }

    @Nullable
    public UUID getQuestTargetEntityUuid(@Nonnull String questId) {
        migrateLegacyGuardHouseQuestTarget();
        String q = questId.trim();
        if (q.isEmpty() || questTargetEntityUuidByQuestId == null) {
            return null;
        }
        String raw = questTargetEntityUuidByQuestId.get(q);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void setQuestTargetEntityUuid(@Nonnull String questId, @Nullable UUID uuid) {
        migrateLegacyGuardHouseQuestTarget();
        String q = questId.trim();
        if (q.isEmpty()) {
            return;
        }
        if (questTargetEntityUuidByQuestId == null) {
            questTargetEntityUuidByQuestId = new LinkedHashMap<>();
        }
        if (uuid == null) {
            questTargetEntityUuidByQuestId.remove(q);
            if (com.hexvane.aetherhaven.AetherhavenConstants.QUEST_HOUSE_GUARD.equals(q)) {
                guardHouseQuestTargetEntityUuid = null;
            }
        } else {
            String s = uuid.toString();
            questTargetEntityUuidByQuestId.put(q, s);
            if (com.hexvane.aetherhaven.AetherhavenConstants.QUEST_HOUSE_GUARD.equals(q)) {
                guardHouseQuestTargetEntityUuid = s;
            }
        }
    }

    public void clearQuestTarget(@Nonnull String questId) {
        setQuestTargetEntityUuid(questId, null);
        clearQuestLandmarkBindings(questId);
    }

    /** The landmarks bound to a quest, by binding name; empty when none. A copy. */
    @Nonnull
    public Map<String, UUID> getQuestLandmarkBindings(@Nonnull String questId) {
        Map<String, String> raw = questLandmarkBindings == null ? null : questLandmarkBindings.get(questId.trim());
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        Map<String, UUID> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : raw.entrySet()) {
            try {
                out.put(e.getKey(), UUID.fromString(e.getValue().trim()));
            } catch (RuntimeException ignored) {
                // A hand-edited row: skip it.
            }
        }
        return out;
    }

    /** Binds a landmark to a quest under a binding name, replacing any landmark bound under that name. */
    public void setQuestLandmarkBinding(@Nonnull String questId, @Nonnull String bind, @Nonnull UUID landmarkId) {
        String q = questId.trim();
        String b = bind.trim();
        if (q.isEmpty() || b.isEmpty()) {
            return;
        }
        if (questLandmarkBindings == null) {
            questLandmarkBindings = new LinkedHashMap<>();
        }
        questLandmarkBindings.computeIfAbsent(q, ignored -> new LinkedHashMap<>()).put(b, landmarkId.toString());
    }

    /** Forgets every landmark bound to a quest (it ended or was given up). */
    public void clearQuestLandmarkBindings(@Nonnull String questId) {
        if (questLandmarkBindings == null) {
            return;
        }
        questLandmarkBindings.remove(questId.trim());
        if (questLandmarkBindings.isEmpty()) {
            questLandmarkBindings = null;
        }
    }

    public boolean hasQuestCompletedForEntity(@Nonnull String questId, @Nonnull UUID entityUuid) {
        String q = questId.trim();
        if (q.isEmpty()) {
            return false;
        }
        if (questCompletedEntityUuids == null) {
            return false;
        }
        List<String> list = questCompletedEntityUuids.get(q);
        if (list == null || list.isEmpty()) {
            return false;
        }
        String want = entityUuid.toString();
        for (String s : list) {
            if (s != null && want.equalsIgnoreCase(s.trim())) {
                return true;
            }
        }
        return false;
    }

    public void markQuestCompletedForEntity(@Nonnull String questId, @Nonnull UUID entityUuid) {
        String q = questId.trim();
        if (q.isEmpty()) {
            return;
        }
        if (questCompletedEntityUuids == null) {
            questCompletedEntityUuids = new LinkedHashMap<>();
        }
        List<String> list = questCompletedEntityUuids.computeIfAbsent(q, k -> new ArrayList<>());
        String s = entityUuid.toString();
        for (String existing : list) {
            if (existing != null && s.equalsIgnoreCase(existing.trim())) {
                return;
            }
        }
        list.add(s);
    }

    @Nullable
    public UUID getGuardHouseQuestTargetEntityUuid() {
        return getQuestTargetEntityUuid(com.hexvane.aetherhaven.AetherhavenConstants.QUEST_HOUSE_GUARD);
    }

    public void setGuardHouseQuestTargetEntityUuid(@Nullable UUID uuid) {
        setQuestTargetEntityUuid(com.hexvane.aetherhaven.AetherhavenConstants.QUEST_HOUSE_GUARD, uuid);
    }

    /**
     * Updates quest target entity uuid references after villager reset or revival.
     *
     * @return true when any reference was updated
     */
    public boolean replaceEntityUuidInQuestTargets(@Nonnull UUID oldUuid, @Nonnull UUID newUuid) {
        if (oldUuid.equals(newUuid)) {
            return false;
        }
        migrateLegacyGuardHouseQuestTarget();
        String oldS = oldUuid.toString();
        String newS = newUuid.toString();
        boolean changed = false;
        if (questTargetEntityUuidByQuestId != null) {
            for (Map.Entry<String, String> e : new ArrayList<>(questTargetEntityUuidByQuestId.entrySet())) {
                String v = e.getValue();
                if (v != null && oldS.equalsIgnoreCase(v.trim())) {
                    questTargetEntityUuidByQuestId.put(e.getKey(), newS);
                    changed = true;
                }
            }
        }
        if (guardHouseQuestTargetEntityUuid != null && oldS.equalsIgnoreCase(guardHouseQuestTargetEntityUuid.trim())) {
            guardHouseQuestTargetEntityUuid = newS;
            changed = true;
        }
        return changed;
    }

    @Nonnull
    public List<PlotInstance> getPlotInstances() {
        if (plotInstances == null) {
            plotInstances = new ArrayList<>();
        }
        return plotInstances;
    }

    public void addPlotInstance(@Nonnull PlotInstance instance) {
        getPlotInstances().add(instance);
    }

    @Nonnull
    public List<WallSegmentRecord> getWallSegments() {
        if (wallSegments == null) {
            wallSegments = new ArrayList<>();
        }
        return wallSegments;
    }

    public void addWallSegment(@Nonnull WallSegmentRecord segment) {
        getWallSegments().add(segment);
    }

    public boolean removeWallSegment(@Nonnull UUID segmentId) {
        return getWallSegments().removeIf(s -> s.getSegmentId().equals(segmentId));
    }

    @Nullable
    public WallSegmentRecord findWallSegmentById(@Nonnull UUID segmentId) {
        for (WallSegmentRecord s : getWallSegments()) {
            if (s.getSegmentId().equals(segmentId)) {
                return s;
            }
        }
        return null;
    }

    @Nullable
    public WallSegmentRecord findWallSegmentAtBlock(int x, int y, int z) {
        for (WallSegmentRecord s : getWallSegments()) {
            if (s.containsBlock(x, y, z)) {
                return s;
            }
        }
        return null;
    }

    @Nullable
    public PlotFootprintRecord findOverlappingNonWallPlot(@Nonnull PlotFootprintRecord candidate, @Nullable UUID excludePlotId) {
        for (PlotInstance p : getPlotInstances()) {
            if (excludePlotId != null && p.getPlotId().equals(excludePlotId)) {
                continue;
            }
            if (p.intersectsFootprint(candidate)) {
                return p.toFootprint();
            }
        }
        return null;
    }

    @Nullable
    public PlotFootprintRecord findOverlappingWallFootprint(
        @Nonnull PlotFootprintRecord candidate,
        @Nullable UUID excludePlotId,
        @Nullable UUID excludeSegmentId
    ) {
        for (PlotInstance p : getPlotInstances()) {
            if (excludePlotId != null && p.getPlotId().equals(excludePlotId)) {
                continue;
            }
            if (p.intersectsFootprint(candidate)) {
                return p.toFootprint();
            }
        }
        for (WallSegmentRecord s : getWallSegments()) {
            if (excludeSegmentId != null && s.getSegmentId().equals(excludeSegmentId)) {
                continue;
            }
            if (s.intersectsFootprint(candidate)) {
                return s.toFootprint();
            }
        }
        return null;
    }

    /** Removes a registered plot (e.g. plot sign picked up). @return true if a row was removed */
    public boolean removePlotInstance(@Nonnull UUID plotId) {
        return getPlotInstances().removeIf(p -> p.getPlotId().equals(plotId));
    }

    @Nullable
    public PlotInstance findPlotById(@Nonnull UUID plotId) {
        for (PlotInstance p : getPlotInstances()) {
            if (p.getPlotId().equals(plotId)) {
                return p;
            }
        }
        return null;
    }

    /** First complete plot whose footprint contains the block (for POI tool placement). */
    @Nullable
    public PlotInstance findCompletePlotContaining(int x, int y, int z) {
        for (PlotInstance p : getPlotInstances()) {
            if (p.containsWorldBlock(x, y, z)) {
                return p;
            }
        }
        return null;
    }

    @Nullable
    public PlotFootprintRecord findOverlappingPlot(@Nonnull PlotFootprintRecord candidate) {
        return findOverlappingPlot(candidate, null);
    }

    /**
     * @param excludePlotId optional plot to ignore (e.g. building being relocated).
     */
    @Nullable
    public PlotFootprintRecord findOverlappingPlot(@Nonnull PlotFootprintRecord candidate, @Nullable UUID excludePlotId) {
        for (PlotInstance p : getPlotInstances()) {
            if (excludePlotId != null && p.getPlotId().equals(excludePlotId)) {
                continue;
            }
            if (p.intersectsFootprint(candidate)) {
                return p.toFootprint();
            }
        }
        return null;
    }

    public boolean hasQuestActive(@Nonnull String questId) {
        return normalizedQuestSet(activeQuestIds).contains(questId);
    }

    public boolean hasQuestCompleted(@Nonnull String questId) {
        return normalizedQuestSet(completedQuestIds).contains(questId);
    }

    /** Removes a quest id from the town wide completed list (used when migrating to per entity repeat). */
    public void clearGlobalQuestCompletion(@Nonnull String questId) {
        String q = questId.trim();
        if (q.isEmpty()) {
            return;
        }
        Set<String> done = normalizedQuestSet(completedQuestIds);
        if (!done.remove(q)) {
            return;
        }
        completedQuestIds = new ArrayList<>(done);
    }

    /**
     * True if the quest is active or was completed. Used when job buildings finish so promotion still runs if the
     * quest was turned in before the construction hook applied (or the hook failed earlier).
     */
    public boolean hasQuestActiveOrCompleted(@Nonnull String questId) {
        String q = questId.trim();
        if (q.isEmpty()) {
            return false;
        }
        return hasQuestActive(q) || hasQuestCompleted(q);
    }

    /** True once the town has been given this quest by itself, whatever became of it. */
    public boolean wasQuestAutoStarted(@Nonnull String questId) {
        return autoStartedQuestIds != null && autoStartedQuestIds.contains(questId.trim());
    }

    /** @return false when it was already marked */
    public boolean markQuestAutoStarted(@Nonnull String questId) {
        String q = questId.trim();
        if (q.isEmpty() || wasQuestAutoStarted(q)) {
            return false;
        }
        if (autoStartedQuestIds == null) {
            autoStartedQuestIds = new ArrayList<>();
        }
        autoStartedQuestIds.add(q);
        return true;
    }

    public void addActiveQuest(@Nonnull String questId) {
        String q = questId.trim();
        if (q.isEmpty()) {
            return;
        }
        Set<String> done = normalizedQuestSet(completedQuestIds);
        if (done.contains(q)) {
            return;
        }
        Set<String> active = normalizedQuestSet(activeQuestIds);
        active.add(q);
        activeQuestIds = new ArrayList<>(active);
    }

    public void completeQuest(@Nonnull String questId) {
        String q = questId.trim();
        if (q.isEmpty()) {
            return;
        }
        Set<String> active = normalizedQuestSet(activeQuestIds);
        active.remove(q);
        activeQuestIds = new ArrayList<>(active);
        Set<String> done = normalizedQuestSet(completedQuestIds);
        boolean newlyDone = done.add(q);
        completedQuestIds = new ArrayList<>(done);
        if(com.hexvane.aetherhaven.halloween.HalloweenResident.RESCUE_QUEST.equals(q))halloweenRescue().complete();
        clearQuestObjectiveProgress(q);
        clearQuestKillProgress(q);
        clearQuestTarget(q);
        if (newlyDone) {
            com.hexvane.aetherhaven.plugin.CuriosityEvents.post(com.hexvane.aetherhaven.plugin.CuriosityEvents.QUEST_COMPLETED,
                eventTownId(), null, java.util.Map.of("questId", q));
        }
    }

    public void clearActiveQuest(@Nonnull String questId) {
        String q = questId.trim();
        if (q.isEmpty()) {
            return;
        }
        Set<String> active = normalizedQuestSet(activeQuestIds);
        active.remove(q);
        activeQuestIds = new ArrayList<>(active);
        clearQuestObjectiveProgress(q);
        clearQuestKillProgress(q);
        clearQuestTarget(q);
    }

    /**
     * Completes a {@code per_entity} quest for one NPC without marking the whole town as done for that quest id.
     */
    public void completeQuestForEntity(@Nonnull String questId, @Nonnull UUID entityUuid) {
        String q = questId.trim();
        if (q.isEmpty()) {
            return;
        }
        Set<String> active = normalizedQuestSet(activeQuestIds);
        active.remove(q);
        activeQuestIds = new ArrayList<>(active);
        boolean newlyDone = !hasQuestCompletedForEntity(q, entityUuid);
        markQuestCompletedForEntity(q, entityUuid);
        clearQuestObjectiveProgress(q);
        clearQuestKillProgress(q);
        clearQuestTarget(q);
        if (newlyDone) {
            com.hexvane.aetherhaven.plugin.CuriosityEvents.post(com.hexvane.aetherhaven.plugin.CuriosityEvents.QUEST_COMPLETED,
                eventTownId(), null, java.util.Map.of("questId", q, "entity", entityUuid.toString()));
        }
    }

    /** Initializes persisted objective entries without replacing progress from an existing save. */
    public void initQuestObjectiveProgress(@Nonnull String questId, @Nonnull List<String> trackableObjectiveIds) {
        if (trackableObjectiveIds.isEmpty()) {
            return;
        }
        if (questObjectiveProgress == null) {
            questObjectiveProgress = new LinkedHashMap<>();
        }
        Map<String, Boolean> m = questObjectiveProgress.computeIfAbsent(questId.trim(), k -> new LinkedHashMap<>());
        for (String oid : trackableObjectiveIds) {
            if (oid != null && !oid.isBlank()) {
                m.putIfAbsent(oid.trim(), Boolean.FALSE);
            }
        }
    }

    public boolean isQuestObjectiveComplete(@Nonnull String questId, @Nonnull String objectiveId) {
        if (questObjectiveProgress == null) {
            return false;
        }
        Map<String, Boolean> objectives = questObjectiveProgress.get(questId.trim());
        if (objectives == null) {
            return false;
        }
        return Boolean.TRUE.equals(objectives.get(objectiveId.trim()));
    }

    /**
     * Marks an objective complete.
     *
     * @return true only when persisted state changed
     */
    public boolean completeQuestObjective(@Nonnull String questId, @Nonnull String objectiveId) {
        String qid = questId.trim();
        String oid = objectiveId.trim();
        if (qid.isEmpty() || oid.isEmpty()) {
            return false;
        }
        if (questObjectiveProgress == null) {
            questObjectiveProgress = new LinkedHashMap<>();
        }
        Map<String, Boolean> objectives =
            questObjectiveProgress.computeIfAbsent(qid, ignored -> new LinkedHashMap<>());
        return !Boolean.TRUE.equals(objectives.put(oid, Boolean.TRUE));
    }

    @Nonnull
    public Map<String, Boolean> getQuestObjectiveProgressSnapshot(@Nonnull String questId) {
        if (questObjectiveProgress == null) {
            return Map.of();
        }
        Map<String, Boolean> objectives = questObjectiveProgress.get(questId.trim());
        return objectives != null
            ? Collections.unmodifiableMap(new LinkedHashMap<>(objectives))
            : Map.of();
    }

    public void clearQuestObjectiveProgress(@Nonnull String questId) {
        if (questObjectiveProgress != null) {
            questObjectiveProgress.remove(questId.trim());
        }
    }

    @Nonnull
    public List<String> getActiveQuestIdsSnapshot() {
        return List.copyOf(new ArrayList<>(normalizedQuestSet(activeQuestIds)));
    }

    @Nonnull
    public List<String> getCompletedQuestIdsSnapshot() {
        return List.copyOf(new ArrayList<>(normalizedQuestSet(completedQuestIds)));
    }

    @Nonnull
    private static Set<String> normalizedQuestSet(@Nullable List<String> list) {
        Set<String> s = new LinkedHashSet<>();
        if (list != null) {
            for (String x : list) {
                if (x != null && !x.isBlank()) {
                    s.add(x.trim());
                }
            }
        }
        return s;
    }

    /** True if any plot is COMPLETE whose stored construction resolves to this gameplay construction id. */
    public boolean hasCompletePlotWithConstruction(
        @Nonnull ConstructionCatalog constructionCatalog,
        @Nonnull String gameplayConstructionId
    ) {
        String c = gameplayConstructionId.trim();
        if (c.isEmpty()) {
            return false;
        }
        for (PlotInstance p : getPlotInstances()) {
            if (p.getState() == PlotInstanceState.COMPLETE
                && constructionCatalog.matchesGameplayConstruction(p.getConstructionId(), c)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public PlotInstance findCompletePlotWithConstruction(
        @Nonnull ConstructionCatalog constructionCatalog,
        @Nonnull String gameplayConstructionId
    ) {
        String c = gameplayConstructionId.trim();
        if (c.isEmpty()) {
            return null;
        }
        for (PlotInstance p : getPlotInstances()) {
            if (p.getState() == PlotInstanceState.COMPLETE
                && constructionCatalog.matchesGameplayConstruction(p.getConstructionId(), c)) {
                return p;
            }
        }
        return null;
    }

    /**
     * Prefer a COMPLETE plot whose stored construction id equals {@code workConstructionId}, then fall back to
     * variant/counts-as matching. Avoids picking an unrelated alias match (e.g. generic {@code plot_house} before
     * {@code plot_hobbit_shop} when both count as house).
     */
    @Nullable
    public PlotInstance findCompletePlotForWorkConstruction(
        @Nonnull ConstructionCatalog constructionCatalog,
        @Nonnull String workConstructionId
    ) {
        String work = workConstructionId.trim();
        if (work.isEmpty()) {
            return null;
        }
        for (PlotInstance p : getPlotInstances()) {
            if (p.getState() == PlotInstanceState.COMPLETE && work.equals(p.getConstructionId())) {
                return p;
            }
        }
        for (PlotInstance p : getPlotInstances()) {
            if (p.getState() == PlotInstanceState.COMPLETE
                && constructionCatalog.matchesGameplayConstruction(p.getConstructionId(), work)) {
                return p;
            }
        }
        return null;
    }

    /** True when {@code plot} is the villager's dedicated workplace (not merely a shared house alias). */
    public static boolean isPlotWorkplaceForConstruction(
        @Nonnull ConstructionCatalog constructionCatalog,
        @Nullable PlotInstance plot,
        @Nonnull String workConstructionId
    ) {
        if (plot == null || plot.getState() != PlotInstanceState.COMPLETE) {
            return false;
        }
        String stored = plot.getConstructionId();
        if (stored == null || stored.isBlank()) {
            return false;
        }
        String work = workConstructionId.trim();
        if (work.isEmpty()) {
            return false;
        }
        if (stored.equals(work)) {
            return true;
        }
        return constructionCatalog.matchesGameplayConstruction(stored, work);
    }

    /**
     * All COMPLETE plots whose stored {@link PlotInstance#getConstructionId()} resolves to {@code gameplayConstructionId}.
     */
    @Nonnull
    public List<PlotInstance> listCompletePlotsWithGameplayConstruction(
        @Nonnull ConstructionCatalog constructionCatalog,
        @Nonnull String gameplayConstructionId
    ) {
        String c = gameplayConstructionId.trim();
        List<PlotInstance> out = new ArrayList<>();
        if (c.isEmpty()) {
            return out;
        }
        for (PlotInstance p : getPlotInstances()) {
            if (p.getState() == PlotInstanceState.COMPLETE
                && constructionCatalog.matchesGameplayConstruction(p.getConstructionId(), c)) {
                out.add(p);
            }
        }
        return out;
    }

    /** Plot ids for {@link #listCompletePlotsWithGameplayConstruction} (variant-aware via {@link ConstructionCatalog}). */
    @Nonnull
    public List<UUID> listCompletePlotIdsWithGameplayConstruction(
        @Nonnull ConstructionCatalog constructionCatalog,
        @Nonnull String gameplayConstructionId
    ) {
        List<PlotInstance> plots = listCompletePlotsWithGameplayConstruction(constructionCatalog, gameplayConstructionId);
        List<UUID> out = new ArrayList<>(plots.size());
        for (PlotInstance p : plots) {
            out.add(p.getPlotId());
        }
        return out;
    }

    /**
     * True if this villager NPC is listed as home resident on any complete residential plot in this town
     * (used for house-quest dialogue completion after assignment). Uses {@link ConstructionCatalog#matchesGameplayConstruction}
     * so variant houses ({@code countsAsConstructionId} including {@link AetherhavenConstants#CONSTRUCTION_PLOT_HOUSE}) count.
     */
    public boolean isNpcHomeResidentOnHousePlot(@Nonnull UUID npcEntityUuid, @Nonnull ConstructionCatalog constructionCatalog) {
        for (PlotInstance p : getPlotInstances()) {
            if (p.getState() != PlotInstanceState.COMPLETE) {
                continue;
            }
            // A bed in a repaired outpost's fort is a home too (landmarks design 12.1): its resident is housed.
            if (p.getOutpostId() == null && !constructionCatalog.matchesGameplayConstruction(
                p.getConstructionId(),
                AetherhavenConstants.CONSTRUCTION_PLOT_HOUSE
            )) {
                continue;
            }
            if (p.hasHomeResident(npcEntityUuid)) {
                return true;
            }
        }
        return false;
    }

    /** If {@code residentUuid} is home in another plot, clears that assignment (one home per villager). */
    public void clearHomeResidentFromOtherPlots(@Nonnull UUID exceptPlotId, @Nonnull UUID residentUuid) {
        for (PlotInstance p : getPlotInstances()) {
            if (p.getPlotId().equals(exceptPlotId)) {
                continue;
            }
            if (p.hasHomeResident(residentUuid)) {
                p.clearHomeResidentUuid(residentUuid);
            }
        }
    }

    public long getTreasuryGoldCoinCount() {
        return Math.max(0L, treasuryGoldCoinCount);
    }

    public void setTreasuryGoldCoinCount(long count) {
        this.treasuryGoldCoinCount = Math.max(0L, count);
    }

    public void addTreasuryGoldCoins(long delta) {
        if (delta == 0L) {
            return;
        }
        long next = getTreasuryGoldCoinCount() + delta;
        this.treasuryGoldCoinCount = Math.max(0L, next);
    }

    @Nonnull
    public Set<String> reimbursedRetiredPlotIds() {
        if (reimbursedRetiredPlotIds == null) {
            reimbursedRetiredPlotIds = new LinkedHashSet<>();
        }
        return reimbursedRetiredPlotIds;
    }

    public long getPendingRetiredBuildingGoldNotice() {
        return Math.max(0L, pendingRetiredBuildingGoldNotice);
    }

    public void addPendingRetiredBuildingGoldNotice(long gold) {
        if (gold <= 0L) {
            return;
        }
        pendingRetiredBuildingGoldNotice = getPendingRetiredBuildingGoldNotice() + gold;
    }

    public long consumePendingRetiredBuildingGoldNotice() {
        long gold = getPendingRetiredBuildingGoldNotice();
        pendingRetiredBuildingGoldNotice = 0L;
        return gold;
    }

    @Nonnull
    private Map<String, Long> playerShopSafeGoldMap() {
        if (playerShopSafeGoldByPlayerUuid == null) {
            playerShopSafeGoldByPlayerUuid = new LinkedHashMap<>();
        }
        return playerShopSafeGoldByPlayerUuid;
    }

    public long getPlayerShopSafeGold(@Nonnull UUID playerUuid) {
        Long v = playerShopSafeGoldMap().get(playerUuid.toString());
        return v != null ? Math.max(0L, v) : 0L;
    }

    public void addPlayerShopSafeGold(@Nonnull UUID playerUuid, long delta) {
        if (delta <= 0L) {
            return;
        }
        String key = playerUuid.toString();
        long next = getPlayerShopSafeGold(playerUuid) + delta;
        playerShopSafeGoldMap().put(key, next);
    }

    /** Removes up to {@code amount} from the player's safe balance; returns amount actually removed. */
    public long withdrawPlayerShopSafeGold(@Nonnull UUID playerUuid, long amount) {
        if (amount <= 0L) {
            return 0L;
        }
        String key = playerUuid.toString();
        long bal = getPlayerShopSafeGold(playerUuid);
        long take = Math.min(bal, amount);
        if (take <= 0L) {
            return 0L;
        }
        long remain = bal - take;
        if (remain <= 0L) {
            playerShopSafeGoldMap().remove(key);
        } else {
            playerShopSafeGoldMap().put(key, remain);
        }
        return take;
    }

    @Nullable
    public Long getTreasuryLastTaxEpochDay() {
        return treasuryLastTaxEpochDay;
    }

    public void setTreasuryLastTaxEpochDay(@Nullable Long epochDay) {
        this.treasuryLastTaxEpochDay = epochDay;
    }

    @Nullable
    public Long getTreasuryLastTaxGameLocalDateEpochDay() {
        return treasuryLastTaxGameLocalDateEpochDay;
    }

    public void setTreasuryLastTaxGameLocalDateEpochDay(@Nullable Long epochDay) {
        this.treasuryLastTaxGameLocalDateEpochDay = epochDay;
    }

    @Nullable
    public String getCharterTaxPolicy() {
        return charterTaxPolicy != null && !charterTaxPolicy.isBlank() ? charterTaxPolicy.trim() : null;
    }

    public void setCharterTaxPolicy(@Nullable String charterTaxPolicy) {
        this.charterTaxPolicy = charterTaxPolicy != null ? charterTaxPolicy.trim() : null;
    }

    @Nullable
    public CharterTaxPolicy getCharterTaxPolicyEnum() {
        return CharterTaxPolicy.fromId(getCharterTaxPolicy());
    }

    @Nullable
    public String getCharterSpecialization() {
        return charterSpecialization != null && !charterSpecialization.isBlank() ? charterSpecialization.trim() : null;
    }

    public void setCharterSpecialization(@Nullable String charterSpecialization) {
        this.charterSpecialization = charterSpecialization != null ? charterSpecialization.trim() : null;
    }

    @Nullable
    public CharterSpecialization getCharterSpecializationEnum() {
        return CharterSpecialization.fromId(getCharterSpecialization());
    }

    /** Morning founder-monument tax bonus: one multiplier regardless of how many monuments are placed. */
    public boolean isFounderMonumentActive() {
        return founderMonumentCount > 0;
    }

    public int getFounderMonumentCount() {
        return founderMonumentCount;
    }

    public void incrementFounderMonumentPlaced() {
        founderMonumentCount++;
        founderMonumentActive = founderMonumentCount > 0;
    }

    public void decrementFounderMonumentPlaced() {
        if (founderMonumentCount > 0) {
            founderMonumentCount--;
        }
        founderMonumentActive = founderMonumentCount > 0;
    }

    @Nullable
    public String getActiveFeastKind() {
        return activeFeastKind != null && !activeFeastKind.isBlank() ? activeFeastKind.trim() : null;
    }

    public void setActiveFeastKind(@Nullable String activeFeastKind) {
        this.activeFeastKind = activeFeastKind != null && !activeFeastKind.isBlank() ? activeFeastKind.trim() : null;
    }

    @Nullable
    public Long getActiveFeastEndExclusiveDawnDay() {
        return activeFeastEndExclusiveDawnDay;
    }

    public void setActiveFeastEndExclusiveDawnDay(@Nullable Long activeFeastEndExclusiveDawnDay) {
        this.activeFeastEndExclusiveDawnDay = activeFeastEndExclusiveDawnDay;
    }

    @Nullable
    public Long getFeastBerrycircleCooldownEndExclusiveDawnDay() {
        return feastBerrycircleCooldownEndExclusiveDawnDay;
    }

    public void setFeastBerrycircleCooldownEndExclusiveDawnDay(@Nullable Long feastBerrycircleCooldownEndExclusiveDawnDay) {
        this.feastBerrycircleCooldownEndExclusiveDawnDay = feastBerrycircleCooldownEndExclusiveDawnDay;
    }

    @Nullable
    public String getFeastGatherPoiId() {
        return feastGatherPoiId != null && !feastGatherPoiId.isBlank() ? feastGatherPoiId.trim() : null;
    }

    public void setFeastGatherPoiId(@Nullable String feastGatherPoiId) {
        this.feastGatherPoiId = feastGatherPoiId != null && !feastGatherPoiId.isBlank() ? feastGatherPoiId.trim() : null;
    }

    public long getFeastGatherDeadlineEpochMs() {
        return feastGatherDeadlineEpochMs;
    }

    public void setFeastGatherDeadlineEpochMs(long feastGatherDeadlineEpochMs) {
        this.feastGatherDeadlineEpochMs = feastGatherDeadlineEpochMs;
    }

    /** True when a festival is holding a player's item for this town. Never creates the record. */
    public boolean hasFestivalHeldItems() {
        return festivalHeldItems != null && !festivalHeldItems.isEmpty();
    }

    /** The items festivals hold for this town's players, created on first use. Save the town after changing it. */
    @Nonnull
    public com.hexvane.aetherhaven.festival.FestivalHeldItems festivalHeldItems() {
        if (festivalHeldItems == null) {
            festivalHeldItems = new com.hexvane.aetherhaven.festival.FestivalHeldItems();
        }
        return festivalHeldItems;
    }

    /** Drops the record from the save once it holds nothing. Do not keep a reference to it across this call. */
    public void releaseFestivalHeldItemsIfEmpty() {
        if (festivalHeldItems != null && festivalHeldItems.isEmpty()) {
            festivalHeldItems = null;
        }
    }

    @Nullable
    public String getActiveFestivalId() {
        return activeFestivalId != null && !activeFestivalId.isBlank() ? activeFestivalId.trim() : null;
    }

    @Nullable
    public String getActiveFestivalLayoutId() { return activeFestivalLayoutId; }

    public void setActiveFestivalLayoutId(@Nullable String id) { activeFestivalLayoutId = id; }

    public void setActiveFestivalId(@Nullable String activeFestivalId) {
        this.activeFestivalId = activeFestivalId != null && !activeFestivalId.isBlank() ? activeFestivalId.trim() : null;
    }

    @Nullable
    public UUID getActiveFestivalPlotId() {
        if (activeFestivalPlotId == null || activeFestivalPlotId.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(activeFestivalPlotId.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public void setActiveFestivalPlotId(@Nullable UUID plotId) {
        this.activeFestivalPlotId = plotId != null ? plotId.toString() : null;
    }

    public long getActiveFestivalEndEpochMinute() {
        return activeFestivalEndEpochMinute;
    }

    public void setActiveFestivalEndEpochMinute(long activeFestivalEndEpochMinute) {
        this.activeFestivalEndEpochMinute = activeFestivalEndEpochMinute;
    }

    @Nonnull
    public List<String> getActiveFestivalSpotPoiIds() {
        return activeFestivalSpotPoiIds != null ? List.copyOf(activeFestivalSpotPoiIds) : List.of();
    }

    public void setActiveFestivalSpotPoiIds(@Nullable List<String> ids) {
        this.activeFestivalSpotPoiIds = ids != null && !ids.isEmpty() ? new ArrayList<>(ids) : null;
    }

    @Nonnull
    public List<String> getActiveFestivalNpcEntityUuids() {
        return activeFestivalNpcEntityUuids != null ? List.copyOf(activeFestivalNpcEntityUuids) : List.of();
    }

    public void setActiveFestivalNpcEntityUuids(@Nullable List<String> uuids) {
        this.activeFestivalNpcEntityUuids = uuids != null && !uuids.isEmpty() ? new ArrayList<>(uuids) : null;
    }

    @Nullable
    public String getVisitingMerchantId() {
        return visitingMerchantId;
    }

    @Nullable
    public String getVisitingMerchantEntityUuid() {
        return visitingMerchantEntityUuid;
    }

    public long getVisitingMerchantEndEpochMinute() {
        return visitingMerchantEndEpochMinute;
    }

    public long getVisitingMerchantLastDay() {
        return visitingMerchantLastDay;
    }

    public void setVisitingMerchant(@Nonnull String merchantId, @Nonnull String entityUuid, long endEpochMinute, long epochDay) {
        this.visitingMerchantId = merchantId;
        this.visitingMerchantEntityUuid = entityUuid;
        this.visitingMerchantEndEpochMinute = endEpochMinute;
        this.visitingMerchantLastDay = epochDay;
    }

    public void clearVisitingMerchant() {
        this.visitingMerchantId = null;
        this.visitingMerchantEntityUuid = null;
        this.visitingMerchantEndEpochMinute = 0L;
    }

    /** Clears every field the running festival owns (called when the square swaps back to its everyday prefab). */
    public void clearActiveFestival() {
        this.activeFestivalId = null;
        this.activeFestivalLayoutId = null;
        this.activeFestivalPlotId = null;
        this.activeFestivalEndEpochMinute = 0L;
        this.activeFestivalSpotPoiIds = null;
        this.activeFestivalNpcEntityUuids = null;
    }

    @Nullable
    public String getSelectedFestivalLookId(@Nullable String baseFestivalId) {
        if (baseFestivalId == null || baseFestivalId.isBlank() || selectedFestivalLookByBaseId == null) {
            return null;
        }
        String raw = selectedFestivalLookByBaseId.get(baseFestivalId.trim());
        return raw != null && !raw.isBlank() ? raw.trim() : null;
    }

    public void setSelectedFestivalLookId(@Nonnull String baseFestivalId, @Nullable String lookId) {
        String base = baseFestivalId.trim();
        if (base.isEmpty()) {
            return;
        }
        if (selectedFestivalLookByBaseId == null) {
            selectedFestivalLookByBaseId = new LinkedHashMap<>();
        }
        if (lookId == null || lookId.isBlank()) {
            selectedFestivalLookByBaseId.remove(base);
            if (selectedFestivalLookByBaseId.isEmpty()) {
                selectedFestivalLookByBaseId = null;
            }
            return;
        }
        selectedFestivalLookByBaseId.put(base, lookId.trim());
    }

    /** Drops any town look selection that pointed at this look id (used when a download is removed). */
    public void clearSelectedFestivalLookIfMatches(@Nullable String lookId) {
        if (lookId == null || lookId.isBlank() || selectedFestivalLookByBaseId == null) {
            return;
        }
        String want = lookId.trim();
        selectedFestivalLookByBaseId.entrySet().removeIf(e -> want.equals(e.getValue()));
        if (selectedFestivalLookByBaseId.isEmpty()) {
            selectedFestivalLookByBaseId = null;
        }
    }

    public int getQuestBoardRankXp() {
        migrateQuestBoardFieldsIfNeeded();
        return questBoardRankXp;
    }

    public void setQuestBoardRankXp(int questBoardRankXp) {
        migrateQuestBoardFieldsIfNeeded();
        this.questBoardRankXp = Math.max(0, questBoardRankXp);
    }

    public void addQuestBoardRankXp(int amount) {
        if (amount <= 0) {
            return;
        }
        setQuestBoardRankXp(getQuestBoardRankXp() + amount);
    }

    @Nullable
    public Long getQuestBoardLastRefreshOnlineDawnDay() {
        return questBoardLastRefreshOnlineDawnDay;
    }

    public void setQuestBoardLastRefreshOnlineDawnDay(long epochDay) {
        this.questBoardLastRefreshOnlineDawnDay = epochDay;
    }

    @Nonnull
    public List<com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord> getQuestBoardSlots() {
        migrateQuestBoardFieldsIfNeeded();
        return questBoardSlots;
    }

    public void ensureQuestBoardSlotCount(int count) {
        migrateQuestBoardFieldsIfNeeded();
        while (questBoardSlots.size() < count) {
            questBoardSlots.add(com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord.empty());
        }
        while (questBoardSlots.size() > count) {
            questBoardSlots.remove(questBoardSlots.size() - 1);
        }
    }

    private void migrateFurnitureMerchantShopFieldsIfNeeded() {
        if (furnitureMerchantShopSlots == null) {
            furnitureMerchantShopSlots = new ArrayList<>();
        }
        if (furnitureMerchantPaletteShopSlots == null) {
            furnitureMerchantPaletteShopSlots = new ArrayList<>();
        }
    }

    @Nullable
    public Long getFurnitureMerchantShopLastRerollEpochDay() {
        return furnitureMerchantShopLastRerollEpochDay;
    }

    public void setFurnitureMerchantShopLastRerollEpochDay(long epochDay) {
        this.furnitureMerchantShopLastRerollEpochDay = epochDay;
    }

    @Nonnull
    public List<com.hexvane.aetherhaven.propshop.FurnitureMerchantShopSlotRecord> getFurnitureMerchantShopSlots() {
        migrateFurnitureMerchantShopFieldsIfNeeded();
        return furnitureMerchantShopSlots;
    }

    public void ensureFurnitureMerchantShopSlotCount(int count) {
        migrateFurnitureMerchantShopFieldsIfNeeded();
        while (furnitureMerchantShopSlots.size() < count) {
            furnitureMerchantShopSlots.add(
                com.hexvane.aetherhaven.propshop.FurnitureMerchantShopSlotRecord.empty()
            );
        }
        while (furnitureMerchantShopSlots.size() > count) {
            furnitureMerchantShopSlots.remove(furnitureMerchantShopSlots.size() - 1);
        }
    }

    @Nonnull
    public List<com.hexvane.aetherhaven.propshop.FurnitureMerchantPaletteShopSlotRecord>
        getFurnitureMerchantPaletteShopSlots() {
        migrateFurnitureMerchantShopFieldsIfNeeded();
        return furnitureMerchantPaletteShopSlots;
    }

    public void ensureFurnitureMerchantPaletteShopSlotCount(int count) {
        migrateFurnitureMerchantShopFieldsIfNeeded();
        while (furnitureMerchantPaletteShopSlots.size() < count) {
            furnitureMerchantPaletteShopSlots.add(
                com.hexvane.aetherhaven.propshop.FurnitureMerchantPaletteShopSlotRecord.empty()
            );
        }
        while (furnitureMerchantPaletteShopSlots.size() > count) {
            furnitureMerchantPaletteShopSlots.remove(furnitureMerchantPaletteShopSlots.size() - 1);
        }
    }

    @Nonnull
    public List<String> getQuestBoardDrawPool() {
        migrateQuestBoardFieldsIfNeeded();
        return questBoardDrawPool;
    }

    public void setQuestBoardDrawPool(@Nonnull List<String> keys) {
        migrateQuestBoardFieldsIfNeeded();
        this.questBoardDrawPool = new ArrayList<>(keys);
    }

    public void recordQuestBoardComplete(
        @Nonnull UUID playerUuid, long dawnDay, @Nullable String giverRoleId, @Nullable String configEntryId
    ) {
        playerQuestBoardLastCompleteByUuid().put(
            playerUuid.toString(),
            new com.hexvane.aetherhaven.questboard.QuestBoardPlayerCompleteRecord(dawnDay, giverRoleId, configEntryId)
        );
    }

    public void recordQuestBoardFail(@Nonnull UUID playerUuid, long dawnDay) {
        playerQuestBoardLastFailDawnDayByUuid().put(playerUuid.toString(), dawnDay);
    }

    public boolean wasQuestBoardCompleteWithin(
        @Nonnull UUID playerUuid, long currentDawnDay, int withinDays, @Nullable String giverRoleId, @Nullable String configEntryId
    ) {
        migrateQuestBoardCompleteHistoryIfNeeded();
        com.hexvane.aetherhaven.questboard.QuestBoardPlayerCompleteRecord recorded =
            playerQuestBoardLastCompleteByUuid().get(playerUuid.toString());
        if (recorded == null) {
            return false;
        }
        return com.hexvane.aetherhaven.dialogue.DialogueNpcConditionUtil.dawnDayWithin(
            recorded.getDawnDay(),
            currentDawnDay,
            withinDays
        ) && recorded.matchesFilters(giverRoleId, configEntryId);
    }

    public boolean wasQuestBoardCompleteWithin(@Nonnull UUID playerUuid, long currentDawnDay, int withinDays) {
        return wasQuestBoardCompleteWithin(playerUuid, currentDawnDay, withinDays, null, null);
    }

    public boolean wasQuestBoardFailWithin(@Nonnull UUID playerUuid, long currentDawnDay, int withinDays) {
        Long recorded = playerQuestBoardLastFailDawnDayByUuid().get(playerUuid.toString());
        return recorded != null
            && com.hexvane.aetherhaven.dialogue.DialogueNpcConditionUtil.dawnDayWithin(recorded, currentDawnDay, withinDays);
    }

    @Nonnull
    private Map<String, com.hexvane.aetherhaven.questboard.QuestBoardPlayerCompleteRecord> playerQuestBoardLastCompleteByUuid() {
        migrateQuestBoardCompleteHistoryIfNeeded();
        if (playerQuestBoardLastCompleteByUuid == null) {
            playerQuestBoardLastCompleteByUuid = new LinkedHashMap<>();
        }
        return playerQuestBoardLastCompleteByUuid;
    }

    private void migrateQuestBoardCompleteHistoryIfNeeded() {
        if (playerQuestBoardLastCompleteDawnDayByUuid == null || playerQuestBoardLastCompleteDawnDayByUuid.isEmpty()) {
            return;
        }
        if (playerQuestBoardLastCompleteByUuid == null) {
            playerQuestBoardLastCompleteByUuid = new LinkedHashMap<>();
        }
        for (Map.Entry<String, Long> e : playerQuestBoardLastCompleteDawnDayByUuid.entrySet()) {
            if (e.getKey() == null || e.getValue() == null || playerQuestBoardLastCompleteByUuid.containsKey(e.getKey())) {
                continue;
            }
            playerQuestBoardLastCompleteByUuid.put(
                e.getKey(),
                new com.hexvane.aetherhaven.questboard.QuestBoardPlayerCompleteRecord(e.getValue(), null, null)
            );
        }
        playerQuestBoardLastCompleteDawnDayByUuid = null;
    }

    @Nonnull
    private Map<String, Long> playerQuestBoardLastCompleteDawnDayByUuid() {
        if (playerQuestBoardLastCompleteDawnDayByUuid == null) {
            playerQuestBoardLastCompleteDawnDayByUuid = new LinkedHashMap<>();
        }
        return playerQuestBoardLastCompleteDawnDayByUuid;
    }

    @Nonnull
    private Map<String, Long> playerQuestBoardLastFailDawnDayByUuid() {
        if (playerQuestBoardLastFailDawnDayByUuid == null) {
            playerQuestBoardLastFailDawnDayByUuid = new LinkedHashMap<>();
        }
        return playerQuestBoardLastFailDawnDayByUuid;
    }

    @Nullable
    public com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord findAcceptedBoardQuestForGiver(@Nonnull UUID giverEntityUuid) {
        migrateQuestBoardFieldsIfNeeded();
        String id = giverEntityUuid.toString();
        for (com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord slot : questBoardSlots) {
            if (slot.isAccepted() && id.equals(slot.getGiverEntityUuid())) {
                return slot;
            }
        }
        return null;
    }

    @Nonnull
    public List<com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord> findAcceptedBoardQuestsForRole(@Nonnull String giverRoleId) {
        migrateQuestBoardFieldsIfNeeded();
        String role = giverRoleId.trim();
        List<com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord> out = new ArrayList<>();
        for (com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord slot : questBoardSlots) {
            if (slot.isAccepted() && role.equalsIgnoreCase(slot.getGiverRoleId() != null ? slot.getGiverRoleId().trim() : "")) {
                out.add(slot);
            }
        }
        return out;
    }

    @Nullable
    public com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord findBoardSlotByInstanceId(@Nonnull String instanceId) {
        migrateQuestBoardFieldsIfNeeded();
        if (instanceId.isBlank()) {
            return null;
        }
        for (com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord slot : questBoardSlots) {
            if (instanceId.equals(slot.instanceIdOrEmpty())) {
                return slot;
            }
        }
        return null;
    }

    @Nonnull
    public List<com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord> acceptedBoardQuestsSnapshot() {
        migrateQuestBoardFieldsIfNeeded();
        List<com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord> out = new ArrayList<>();
        for (com.hexvane.aetherhaven.questboard.QuestBoardSlotRecord slot : questBoardSlots) {
            if (slot.isAccepted()) {
                out.add(slot);
            }
        }
        return out;
    }

    @Nonnull
    public String getDisplayName() {
        migrateTownSocialFieldsIfNeeded();
        return displayName != null && !displayName.isBlank() ? displayName.trim() : "Town";
    }

    public void setDisplayName(@Nonnull String name) {
        this.displayName = name.trim();
    }

    @Nullable
    public String getPreferredBuildingStyleId() {
        return preferredBuildingStyleId;
    }

    public void setPreferredBuildingStyleId(@Nullable String styleId) {
        if (styleId == null || styleId.isBlank()) {
            this.preferredBuildingStyleId = null;
            return;
        }
        this.preferredBuildingStyleId = styleId.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public boolean hasPreferredBuildingStyle() {
        return preferredBuildingStyleId != null && !preferredBuildingStyleId.isBlank();
    }

    @Nonnull
    public TownDifficultySettings getDifficultySettings() {
        if (difficulty == null) {
            difficulty = TownDifficultySettings.normalUntilChosen();
        }
        return difficulty;
    }

    public void setDifficultySettings(@Nonnull TownDifficultySettings settings) {
        this.difficulty = settings;
    }

    public boolean hasDifficultyChosen() {
        return difficulty != null && difficulty.isDifficultyChosen();
    }

    @Nonnull
    public TownDifficultySettings effectiveDifficultyForGameplay() {
        return DifficultyResolver.effectiveForTown(this);
    }

    @Nonnull
    public Map<String, String> getMemberRolesRaw() {
        migrateTownSocialFieldsIfNeeded();
        return memberRoles;
    }

    public boolean isMemberPlayer(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return false;
        }
        return getMemberRolesRaw().containsKey(playerUuid.toString());
    }

    public boolean hasMemberOrOwner(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return true;
        }
        return getMemberRolesRaw().containsKey(playerUuid.toString());
    }

    /**
     * Owner is not stored in the member map; returns {@link TownMemberRole#BOTH} as a sentinel for "full access".
     * For anyone who is not the owner and not in {@link #getMemberRolesRaw()}, returns null.
     */
    @Nullable
    public TownMemberRole getMemberRoleOrNull(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return TownMemberRole.BOTH;
        }
        String s = getMemberRolesRaw().get(playerUuid.toString());
        if (s == null) {
            return null;
        }
        return TownMemberRole.fromSerialized(s);
    }

    @Nonnull
    public TownMemberPermissions getEffectiveMemberPermissions(@Nonnull UUID playerUuid) {
        migrateTownSocialFieldsIfNeeded();
        String key = playerUuid.toString();
        if (isOwner(playerUuid)) {
            TownMemberPermissions o = getMemberPermissionsMap().get(key);
            return o != null ? o.copy() : TownMemberPermissions.fullMember();
        }
        TownMemberPermissions m = getMemberPermissionsMap().get(key);
        if (m != null) {
            return m.copy();
        }
        if (getMemberRolesRaw().containsKey(key)) {
            return TownMemberPermissions.fromRole(TownMemberRole.fromSerialized(getMemberRolesRaw().get(key))).copy();
        }
        return TownMemberPermissions.fullMember();
    }

    public boolean playerCanPlacePlots(@Nonnull UUID playerUuid) {
        return getEffectiveMemberPermissions(playerUuid).placePlots();
    }

    public boolean playerCanManageConstructions(@Nonnull UUID playerUuid) {
        // Public works (bridges) are built by whoever comes along with the staff.
        if (isPublicWorks()) {
            return true;
        }
        return getEffectiveMemberPermissions(playerUuid).manageConstructions();
    }

    public boolean playerCanSpendTreasuryGold(@Nonnull UUID playerUuid) {
        return getEffectiveMemberPermissions(playerUuid).spendTreasuryGold();
    }

    public boolean playerCanOpenTreasuryPanel(@Nonnull UUID playerUuid) {
        return getEffectiveMemberPermissions(playerUuid).openTreasuryPanel();
    }

    public boolean playerCanAcceptQuests(@Nonnull UUID playerUuid) {
        return getEffectiveMemberPermissions(playerUuid).acceptQuests();
    }

    public boolean playerCanCompleteQuests(@Nonnull UUID playerUuid) {
        return getEffectiveMemberPermissions(playerUuid).completeQuests();
    }

    public boolean playerCanAbandonQuests(@Nonnull UUID playerUuid) {
        return getEffectiveMemberPermissions(playerUuid).abandonQuests();
    }

    public boolean playerCanReviveVillagers(@Nonnull UUID playerUuid) {
        return getEffectiveMemberPermissions(playerUuid).reviveVillagers();
    }

    /** Town owner always may remove plots from the town journal; members need the explicit permission. */
    public boolean playerCanRemovePlots(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return true;
        }
        return getEffectiveMemberPermissions(playerUuid).removePlots();
    }

    /** Town owner always may list on player shop spots; members need the explicit permission. */
    public boolean playerCanUseShopSpots(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return true;
        }
        if (!isMemberPlayer(playerUuid)) {
            return false;
        }
        return getEffectiveMemberPermissions(playerUuid).useShopSpots();
    }

    public boolean playerCanBreakBlocks(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return true;
        }
        if (!hasMemberOrOwner(playerUuid)) {
            return false;
        }
        return getEffectiveMemberPermissions(playerUuid).breakBlocks();
    }

    public boolean playerCanPlaceBlocks(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return true;
        }
        if (!hasMemberOrOwner(playerUuid)) {
            return false;
        }
        return getEffectiveMemberPermissions(playerUuid).placeBlocks();
    }

    public boolean playerCanHarvestBlocks(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return true;
        }
        if (!hasMemberOrOwner(playerUuid)) {
            return false;
        }
        return getEffectiveMemberPermissions(playerUuid).harvestBlocks();
    }

    public boolean playerCanOpenContainers(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return true;
        }
        if (!hasMemberOrOwner(playerUuid)) {
            return false;
        }
        return getEffectiveMemberPermissions(playerUuid).openContainers();
    }

    public boolean playerCanUseDoors(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return true;
        }
        if (!hasMemberOrOwner(playerUuid)) {
            return false;
        }
        return getEffectiveMemberPermissions(playerUuid).useDoors();
    }

    public boolean playerCanClaimTerritoryExpansion(@Nonnull UUID playerUuid) {
        if (isOwner(playerUuid)) {
            return true;
        }
        return playerCanSpendTreasuryGold(playerUuid);
    }

    /** Legacy: true if the player may place plots or manage constructions (any former "build" capability). */
    public boolean playerHasBuildPermission(@Nonnull UUID playerUuid) {
        return playerCanPlacePlots(playerUuid) || playerCanManageConstructions(playerUuid);
    }

    /** Legacy: true if the player may accept, complete, or abandon quests. */
    public boolean playerHasQuestPermission(@Nonnull UUID playerUuid) {
        return playerCanAcceptQuests(playerUuid)
            || playerCanCompleteQuests(playerUuid)
            || playerCanAbandonQuests(playerUuid);
    }

    public void putMember(@Nonnull UUID playerUuid, @Nonnull TownMemberRole role) {
        if (isOwner(playerUuid)) {
            return;
        }
        boolean newlyJoined = !getMemberRolesRaw().containsKey(playerUuid.toString());
        getMemberRolesRaw().put(playerUuid.toString(), role.name());
        getMemberPermissionsMap().put(playerUuid.toString(), TownMemberPermissions.fromRole(role));
        if (newlyJoined) {
            seedSharedCraftRecipeUnlocksForMember(playerUuid);
        }
    }

    /**
     * Queues every town-shared craft recipe for {@code playerUuid} so {@link TownSharedRecipeUnlockService} can apply
     * them when the player is in-world (covers members who join after those quests completed).
     */
    private void seedSharedCraftRecipeUnlocksForMember(@Nonnull UUID playerUuid) {
        migrateSharedRecipeUnlockFieldsIfNeeded();
        for (String rid : townSharedCraftRecipeItemIds) {
            if (rid != null && !rid.isBlank()) {
                queuePendingCraftRecipeUnlock(playerUuid, rid.trim());
            }
        }
    }

    public void addTownSharedCraftRecipeItemId(@Nonnull String recipeItemId) {
        migrateSharedRecipeUnlockFieldsIfNeeded();
        townSharedCraftRecipeItemIds.add(recipeItemId.trim());
    }

    public boolean sharesCraftRecipeItem(@Nonnull String recipeItemId) {
        migrateSharedRecipeUnlockFieldsIfNeeded();
        return townSharedCraftRecipeItemIds.contains(recipeItemId.trim());
    }

    public boolean unlockVillagerCosmetic(@Nonnull String cosmeticId) {
        migrateVillagerCosmeticFieldsIfNeeded();
        String id = cosmeticId.trim();
        if (id.isEmpty()) {
            return false;
        }
        return unlockedVillagerCosmeticIds.add(id);
    }

    public boolean hasVillagerCosmeticUnlocked(@Nonnull String cosmeticId) {
        migrateVillagerCosmeticFieldsIfNeeded();
        return unlockedVillagerCosmeticIds.contains(cosmeticId.trim());
    }

    @Nonnull
    public Set<String> getUnlockedVillagerCosmeticIds() {
        migrateVillagerCosmeticFieldsIfNeeded();
        return Collections.unmodifiableSet(unlockedVillagerCosmeticIds);
    }

    public boolean unlockBlockPalette(@Nonnull String paletteId) {
        migrateBlockPaletteFieldsIfNeeded();
        String id = paletteId.trim();
        if (id.isEmpty()) {
            return false;
        }
        return unlockedBlockPaletteIds.add(id);
    }

    public boolean hasBlockPaletteUnlocked(@Nonnull String paletteId) {
        migrateBlockPaletteFieldsIfNeeded();
        return unlockedBlockPaletteIds.contains(paletteId.trim());
    }

    @Nonnull
    public Set<String> getUnlockedBlockPaletteIds() {
        migrateBlockPaletteFieldsIfNeeded();
        return Collections.unmodifiableSet(unlockedBlockPaletteIds);
    }

    @Nonnull
    public Map<String, String> getVillagerCosmeticOverridesForResident(@Nonnull String residentKey) {
        migrateVillagerCosmeticFieldsIfNeeded();
        Map<String, String> map = villagerCosmeticOverrides.get(residentKey.trim());
        if (map == null || map.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(map));
    }

    public void setVillagerCosmeticOverride(
        @Nonnull String residentKey,
        @Nonnull String slotId,
        @Nullable String cosmeticId
    ) {
        migrateVillagerCosmeticFieldsIfNeeded();
        String key = residentKey.trim();
        String slot = slotId.trim();
        if (key.isEmpty() || slot.isEmpty()) {
            return;
        }
        if (cosmeticId == null
            || cosmeticId.isBlank()
            || "default".equalsIgnoreCase(cosmeticId.trim())) {
            Map<String, String> map = villagerCosmeticOverrides.get(key);
            if (map != null) {
                map.remove(slot);
                if (map.isEmpty()) {
                    villagerCosmeticOverrides.remove(key);
                }
            }
            return;
        }
        villagerCosmeticOverrides
            .computeIfAbsent(key, k -> new LinkedHashMap<>())
            .put(slot, cosmeticId.trim());
    }

    public void replaceVillagerCosmeticOverrides(
        @Nonnull String residentKey,
        @Nonnull Map<String, String> slotToCosmeticId
    ) {
        migrateVillagerCosmeticFieldsIfNeeded();
        String key = residentKey.trim();
        if (key.isEmpty()) {
            return;
        }
        Map<String, String> cleaned = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : slotToCosmeticId.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null || e.getValue().isBlank()) {
                continue;
            }
            if ("default".equalsIgnoreCase(e.getValue().trim())) {
                continue;
            }
            cleaned.put(e.getKey().trim(), e.getValue().trim());
        }
        if (cleaned.isEmpty()) {
            villagerCosmeticOverrides.remove(key);
        } else {
            villagerCosmeticOverrides.put(key, cleaned);
        }
    }

    public void queuePendingCraftRecipeUnlock(@Nonnull UUID playerUuid, @Nonnull String recipeItemId) {
        migrateSharedRecipeUnlockFieldsIfNeeded();
        String key = playerUuid.toString();
        String r = recipeItemId.trim();
        List<String> list = pendingCraftRecipeUnlockByPlayerUuid.computeIfAbsent(key, k -> new ArrayList<>());
        for (String existing : list) {
            if (existing.equals(r)) {
                return;
            }
        }
        list.add(r);
    }

    /**
     * @return a copy of pending recipe ids for this player and clears the pending list for them
     */
    @Nonnull
    public List<String> takeAndClearPendingCraftRecipeUnlocks(@Nonnull UUID playerUuid) {
        migrateSharedRecipeUnlockFieldsIfNeeded();
        List<String> removed = pendingCraftRecipeUnlockByPlayerUuid.remove(playerUuid.toString());
        return removed != null ? new ArrayList<>(removed) : new ArrayList<>();
    }

    public boolean hasPendingCraftRecipeUnlocks(@Nonnull UUID playerUuid) {
        migrateSharedRecipeUnlockFieldsIfNeeded();
        List<String> list = pendingCraftRecipeUnlockByPlayerUuid.get(playerUuid.toString());
        return list != null && !list.isEmpty();
    }

    /**
     * Sets granular permissions for a member or the owner (owner overrides are for testing; management UI remains
     * owner-only in code).
     */
    public void putMemberPermissions(@Nonnull UUID playerUuid, @Nonnull TownMemberPermissions permissions) {
        getMemberPermissionsMap().put(playerUuid.toString(), permissions.copy());
        if (!isOwner(playerUuid)) {
            getMemberRolesRaw().put(playerUuid.toString(), permissions.toCoarseRole().name());
        }
    }

    public boolean removeMember(@Nonnull UUID playerUuid) {
        getMemberPermissionsMap().remove(playerUuid.toString());
        return getMemberRolesRaw().remove(playerUuid.toString()) != null;
    }

    @Nonnull
    public List<TownPendingInvite> getPendingInvites() {
        migrateTownSocialFieldsIfNeeded();
        return pendingInvites;
    }

    public void addPendingInvite(@Nonnull TownPendingInvite invite) {
        UUID invitee = invite.getInviteeUuid();
        getPendingInvites().removeIf(p -> p.getInviteeUuid().equals(invitee));
        getPendingInvites().add(invite);
    }

    public boolean removePendingInviteForInvitee(@Nonnull UUID inviteeUuid) {
        return getPendingInvites().removeIf(p -> p.getInviteeUuid().equals(inviteeUuid));
    }

    @Nullable
    public TownPendingInvite findPendingInvite(@Nonnull UUID inviteeUuid) {
        for (TownPendingInvite p : getPendingInvites()) {
            if (p.getInviteeUuid().equals(inviteeUuid)) {
                return p;
            }
        }
        return null;
    }

    @Nonnull
    public List<UUID> getMemberPlayerUuids() {
        List<UUID> out = new ArrayList<>();
        for (String k : getMemberRolesRaw().keySet()) {
            try {
                out.add(UUID.fromString(k));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return out;
    }
}
