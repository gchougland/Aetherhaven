package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hexvane.aetherhaven.economy.TownEconomyPresence;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.landmark.OutpostPlan;
import com.hexvane.aetherhaven.posting.NpcPosting;
import com.hexvane.aetherhaven.posting.PostingDuty;
import com.hexvane.aetherhaven.posting.PostingEngine;
import com.hexvane.aetherhaven.posting.PostingPlace;
import com.hexvane.aetherhaven.posting.PostingReconciler;
import com.hexvane.aetherhaven.posting.Postings;
import com.hexvane.aetherhaven.production.ProductionResourceZoneAffinity;
import com.hexvane.aetherhaven.quest.data.QuestDefinition;
import com.hexvane.aetherhaven.quest.data.QuestObjective;
import com.hexvane.aetherhaven.tourist.TouristPortalTickService;
import com.hexvane.aetherhaven.tourist.TouristRecord;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.CharterSpecialization;
import com.hexvane.aetherhaven.town.HiredGuardRecord;
import com.hexvane.aetherhaven.town.HouseResidentAssignment;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownSaveCoordinator;
import com.hexvane.aetherhaven.townsfolk.TownsfolkAssignmentKinds;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolCheckoutRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkPoolPersistence;
import com.hexvane.aetherhaven.townsfolk.TownsfolkProgress;
import com.hexvane.aetherhaven.townsfolk.TownsfolkSkill;
import com.hexvane.aetherhaven.townsfolk.data.TownsfolkCharacterDefinition;
import com.hexvane.aetherhaven.ui.NpcPortraitProvider;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Residents and resources of a repaired outpost (design 12): townsfolk posted to sleep in the fort's beds, the
 * specialty they work, production counted on game time into the fort's stockpile, and the dawn carry home to the
 * town's warehouse. Every method runs on the world thread. The rules are in {@link OutpostProduction}.
 *
 * <p>Residents are postings at the outpost with duty {@code RESIDENT}, and hold a bed of the outpost's plot (its
 * home resident slots), so they count as town members, eat with the town and are housed. Core villagers are never
 * offered (design 12.2): only townsfolk the town has from the pool.
 */
public final class OutpostResidentsService {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    public static final String STOCKPILE_BLOCK = "Aetherhaven_Outpost_Stockpile";
    /** Production is counted this often; game time between counts is never lost. */
    private static final long COUNT_EVERY_MS = 2_000L;
    /** The cursor alone moves every count; it is saved this often (goods made save at once). */
    private static final long SAVE_EVERY_MS = 60_000L;

    private OutpostResidentsService() {}

    /** What is kept in memory per outpost while its world runs; rebuilt from the save after a restart. */
    private static final class Runtime {
        long countedAtMs;
        long checkedSettlersAtMs;
        long savedAtMs;
        String shownState = "?";
        boolean zoneKnown;
        Integer zone;
        boolean cribWarned;
        boolean wasLoaded;
    }

    private static final ConcurrentHashMap<String, Runtime> RUNTIME = new ConcurrentHashMap<>();

    @Nonnull
    private static Runtime runtime(@Nonnull OutpostRecord outpost) {
        return RUNTIME.computeIfAbsent(outpost.id(), k -> new Runtime());
    }

    static Message text(@Nonnull String key) {
        return OutpostClaimService.text("residents." + key);
    }

    // ------------------------------------------------------------------------------------------------------------
    // The plan, the beds, the stockpile's place

    /**
     * The outpost's beds (design 12.1: set in the plan, not detected): the fort's beds at its stage (the stage's own
     * count from a Hold on, the plan's before), and the beds of every finished house in its ring (design 13.2).
     */
    public static int beds(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        return fortBeds(world, plugin, town, outpost) + ringBeds(plugin, town, outpost);
    }

    /** The fort's own beds at the outpost's stage. */
    public static int fortBeds(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        OutpostPlan plan = OutpostRepairService.planOf(world, outpost);
        if (plan != null && plan.purchaseGold() > 0) {
            return SettlementOutpostResidents.beds(outpost);
        }
        OutpostPlan.Stage stage = plan == null ? null : OutpostUpgrade.currentStage(plan, outpost.stage());
        if (stage != null && stage.beds() > 0) {
            return stage.beds();
        }
        if (plan != null && plan.beds() > 0) {
            return plan.beds();
        }
        PlotInstance plot = OutpostRepairService.plotOf(town, outpost);
        var def = plot == null ? null : plugin.getConstructionCatalog().get(plot.getConstructionId());
        return def == null ? 0 : Math.max(0, def.getMaxHomeResidents());
    }

    /** Beds of the finished buildings in the outpost's ring (their definition's home residents). */
    public static int ringBeds(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        int n = 0;
        for (Bed b : ringHouses(plugin, town, outpost)) {
            n += b.count();
        }
        return n;
    }

    /** One finished plot of the outpost with beds, and how many: the fort first, then the ring's houses. */
    public record Bed(@Nonnull PlotInstance plot, int count) {}

    @Nonnull
    static List<Bed> ringHouses(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        List<Bed> out = new ArrayList<>();
        for (PlotInstance p : town.getPlotInstances()) {
            if (!p.isRingBuilding() || p.getState() != PlotInstanceState.COMPLETE || !outpost.id().equalsIgnoreCase(p.getOutpostId())) {
                continue;
            }
            var def = plugin.getConstructionCatalog().get(p.getConstructionId());
            int n = def == null ? 0 : Math.max(0, def.getMaxHomeResidents());
            if (n > 0) {
                out.add(new Bed(p, n));
            }
        }
        return out;
    }

    /** Every finished plot of the outpost that holds beds, the fort first. Empty before the repair is done. */
    @Nonnull
    public static List<Bed> bedPlots(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        List<Bed> out = new ArrayList<>();
        PlotInstance fort = OutpostRepairService.plotOf(town, outpost);
        if (fort != null && fort.getState() == PlotInstanceState.COMPLETE) {
            out.add(new Bed(fort, fortBeds(world, plugin, town, outpost)));
        }
        out.addAll(ringHouses(plugin, town, outpost));
        return out;
    }

    /** The beds of one of the outpost's plots (the fort's at its stage, a ring house's from its definition). */
    static int bedsOn(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost,
                      @Nonnull PlotInstance plot) {
        for (Bed b : bedPlots(world, plugin, town, outpost)) {
            if (b.plot().getPlotId().equals(plot.getPlotId())) {
                return b.count();
            }
        }
        return 0;
    }

    /** The specialties residents may choose from: the plan's list, or its one fixed product. */
    @Nonnull
    public static List<OutpostProduction.Specialty> choices(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        OutpostPlan plan = OutpostRepairService.planOf(world, outpost);
        OutpostProductionCatalog catalog = OutpostProductionCatalog.get();
        List<OutpostProduction.Specialty> out = new ArrayList<>();
        if (plan == null) {
            return out;
        }
        if (plan.product() != null && !plan.product().isBlank()) {
            OutpostProduction.Specialty fixed = catalog.specialty(plan.product());
            if (fixed != null) {
                out.add(fixed);
            }
            return out;
        }
        for (String id : plan.specialties()) {
            OutpostProduction.Specialty s = catalog.specialty(id);
            if (s != null) {
                out.add(s);
            }
        }
        return out;
    }

    /** The chosen specialty, or the fixed product, or null. */
    @Nullable
    public static OutpostProduction.Specialty specialtyOf(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        OutpostPlan plan = OutpostRepairService.planOf(world, outpost);
        if (plan != null && plan.product() != null && !plan.product().isBlank()) {
            return OutpostProductionCatalog.get().specialty(plan.product());
        }
        OutpostRecord.Production p = outpost.productionOrNull();
        String chosen = p == null ? null : p.specialty;
        for (OutpostProduction.Specialty s : choices(world, outpost)) {
            if (s.id().equalsIgnoreCase(chosen == null ? "" : chosen)) {
                return s;
            }
        }
        return null;
    }

    /** The world cell of the stockpile, worked out from the plot's anchor and turn as the paste places it. */
    @Nullable
    public static Vector3i stockpileCell(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        PlotInstance plot = OutpostRepairService.plotOf(town, outpost);
        if (plot == null || !plot.hasStoredPrefabWorldAnchor()) {
            return null;
        }
        int[] local = OutpostProductionCatalog.get().stockpileLocal(plot.getConstructionId());
        if (local == null) {
            return null;
        }
        Vector3i anchor = plot.getStoredPrefabWorldAnchor();
        Vector3i d = PrefabLocalOffset.rotate(plot.resolvePrefabYaw(), local[0], local[1], local[2]);
        return new Vector3i(anchor.x + d.x, anchor.y + d.y, anchor.z + d.z);
    }

    /** True for the stockpile block in any of its fill looks. */
    public static boolean isStockpile(@Nullable BlockType type) {
        if (type == null || type.getId() == null) {
            return false;
        }
        String base = type.getDefaultStateKey() == null ? type.getId() : type.getDefaultStateKey();
        return STOCKPILE_BLOCK.equals(base) || STOCKPILE_BLOCK.equals(type.getId());
    }

    // ------------------------------------------------------------------------------------------------------------
    // Residents

    /** The keys of the townsfolk posted to this outpost as residents. */
    @Nonnull
    public static List<String> residentKeys(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        List<String> out = new ArrayList<>();
        Map<String, NpcPosting> postings = town.getPostingsOrNull();
        if (postings == null) {
            return out;
        }
        for (NpcPosting p : postings.values()) {
            PostingPlace place = p.getPlace();
            if (p.getDuty() == PostingDuty.RESIDENT && place != null && place.kind() == PostingPlace.Kind.OUTPOST
                && outpost.id().equalsIgnoreCase(place.id())) {
                out.add(p.getNpcKey());
            }
        }
        return out;
    }

    @Nullable
    static TownsfolkSkill skillOf(@Nullable OutpostProduction.Specialty s) {
        if (s == null) {
            return null;
        }
        for (TownsfolkSkill k : TownsfolkSkill.values()) {
            if (k.id.equalsIgnoreCase(s.skill()) || k.name().equalsIgnoreCase(s.skill())) {
                return k;
            }
        }
        return null;
    }

    /** The residents as production counts them: key and skill in the chosen specialty's skill. */
    @Nonnull
    public static List<OutpostProduction.Resident> residents(
        @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nullable OutpostProduction.Specialty s
    ) {
        TownsfolkSkill skill = skillOf(s);
        List<OutpostProduction.Resident> out = new ArrayList<>();
        for (String key : residentKeys(town, outpost)) {
            TownsfolkProgress progress = town.getTownsfolkProgress().get(Postings.idOf(key).toLowerCase(Locale.ROOT));
            int level = progress == null || skill == null ? TownsfolkProgress.UNTRAINED_SKILL : progress.skill(skill);
            out.add(new OutpostProduction.Resident(key, level));
        }
        return out;
    }

    /** Why a townsfolk cannot become a resident here, or null when they can. */
    public enum Why {
        GUARD,
        VISITOR,
        POSTED_ELSEWHERE,
        BEDS_FULL,
        NOT_HERE,
        GIFT_FIRST,
        /** A newcomer, and the town is below level 2. */
        TOWN_TOO_SMALL,
        /** A newcomer, and the town lacks the food for one more. */
        SHORT_FOOD,
        NOT_ELIGIBLE
    }

    /** One row of the resident page. */
    public record Candidate(
        @Nonnull String characterId, @Nonnull String name, @Nonnull String portrait, int skill, @Nonnull String posting,
        boolean resident, boolean houseQuest, @Nullable Why why
    ) {}

    /** The live entity of a townsfolk of this town, as its records know it. */
    @Nullable
    static UUID entityOf(@Nonnull World world, @Nonnull TownRecord town, @Nonnull String characterId) {
        String key = Postings.townsfolkKey(characterId);
        NpcPosting posting = Postings.postingOf(world, town.getTownId(), key);
        if (posting != null && posting.getEntityUuid() != null) {
            return posting.getEntityUuid();
        }
        // A loaded copy is the surest answer.
        if (world.getEntityStore() != null) {
            List<PostingReconciler.LiveCopy> live = PostingEngine.liveCopies(world.getEntityStore().getStore(), town.getTownId(), key);
            if (!live.isEmpty()) {
                return live.get(0).uuid();
            }
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownsfolkPoolCheckoutRecord checkout = plugin == null ? null
            : TownsfolkPoolPersistence.getOrLoad(world, plugin).checkoutForCharacter(town.getTownId(), characterId);
        if (checkout != null && checkout.getEntityUuid() != null && !checkout.getEntityUuid().isBlank()) {
            try {
                return UUID.fromString(checkout.getEntityUuid().trim());
            } catch (IllegalArgumentException ignored) {
                // fall through to the town's rows
            }
        }
        // The town's own row, as the Postings engine reads it; its UUID follows every respawn.
        for (com.hexvane.aetherhaven.town.ResidentNpcRecord row : town.getResidentNpcRecords()) {
            UUID last = row.getLastEntityUuid();
            if (last != null && !last.equals(new UUID(0L, 0L)) && key.equalsIgnoreCase(Postings.keyOf(row))) {
                return last;
            }
        }
        for (TouristRecord t : town.getTouristRecords()) {
            if (characterId.equalsIgnoreCase(t.getCharacterId()) && t.getEntityUuid() != null) {
                return t.getEntityUuid();
            }
        }
        return posting != null ? posting.lastTombstone() : null;
    }

    /** The house quest of a visitor this town is housing, when the entity is its target. */
    @Nullable
    static QuestDefinition houseQuestFor(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nullable UUID entity) {
        String q = AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK;
        if (entity == null || !town.hasQuestActive(q) || !entity.equals(town.getQuestTargetEntityUuid(q))) {
            return null;
        }
        QuestDefinition def = plugin.getQuestCatalog().get(q);
        return OutpostHousing.housesInABed(def) ? def : null;
    }

    /** The town's townsfolk as the resident page shows them: residents first, then the house quest visitor, by skill. */
    @Nonnull
    public static List<Candidate> candidates(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        Set<String> here = new HashSet<>();
        for (String key : residentKeys(town, outpost)) {
            here.add(Postings.idOf(key).toLowerCase(Locale.ROOT));
        }
        int beds = beds(world, plugin, town, outpost);
        TownsfolkSkill skill = skillOf(specialtyOf(world, outpost));
        String townId = town.getTownId().toString();
        PlotInstance built = OutpostRepairService.plotOf(town, outpost);
        PlotInstance plot = built != null && built.getState() == PlotInstanceState.COMPLETE ? built : null;
        OutpostPlan plan = OutpostRepairService.planOf(world, outpost);
        boolean settlement = plan != null && plan.purchaseGold() > 0;
        List<Candidate> out = new ArrayList<>();
        for (TownsfolkPoolCheckoutRecord rec : TownsfolkPoolPersistence.getOrLoad(world, plugin).getCheckouts().values()) {
            if (!townId.equalsIgnoreCase(rec.getTownId().trim()) || TownsfolkAssignmentKinds.isGuildHallAdventurer(rec.getAssignmentKind())) {
                continue;
            }
            String id = rec.getCharacterId();
            String lower = id.toLowerCase(Locale.ROOT);
            boolean guard = false;
            for (HiredGuardRecord g : town.getHiredGuardRecords()) {
                guard |= id.equalsIgnoreCase(g.getCharacterId());
            }
            boolean member = true;
            for (TouristRecord t : town.getTouristRecords()) {
                if (id.equalsIgnoreCase(t.getCharacterId()) && !t.isCitizen()) {
                    member = false;
                }
            }
            UUID entity = entityOf(world, town, id);
            QuestDefinition houseQuest = houseQuestFor(plugin, town, entity);
            NpcPosting posting = Postings.postingOf(world, town.getTownId(), Postings.townsfolkKey(id));
            PostingPlace place = posting == null ? PostingPlace.TOWN : posting.getPlace();
            boolean resident = here.contains(lower);
            boolean elsewhere = !resident && place != null && place.kind() != PostingPlace.Kind.TOWN;
            Why why = null;
            if (!resident) {
                if (guard) {
                    why = Why.GUARD;
                } else if ((!member && houseQuest == null) || (settlement && houseQuest != null)) {
                    why = Why.VISITOR;
                } else if (elsewhere) {
                    why = Why.POSTED_ELSEWHERE;
                } else if (here.size() >= beds) {
                    why = Why.BEDS_FULL;
                } else if (entity == null) {
                    why = Why.NOT_HERE;
                } else if (houseQuest != null
                    && OutpostHousing.stepFirst(houseQuest, town, AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK) != null) {
                    why = Why.GIFT_FIRST;
                } else if (plot != null) {
                    // The town's own rules for a newcomer taking a bed (town level, food), as for a town house.
                    why = switch (HouseResidentAssignment.checkOutpost(town, plot.getPlotId(), 0, Math.max(1, fortBeds(world, plugin, town, outpost)), entity,
                        plugin.getConstructionCatalog())) {
                        case TOWN_TOO_SMALL -> Why.TOWN_TOO_SMALL;
                        case SHORT_FOOD -> Why.SHORT_FOOD;
                        case NOT_ELIGIBLE -> Why.NOT_ELIGIBLE;
                        default -> null;
                    };
                }
            }
            TownsfolkProgress progress = town.getTownsfolkProgress().get(lower);
            int level = progress == null || skill == null ? TownsfolkProgress.UNTRAINED_SKILL : progress.skill(skill);
            TownsfolkCharacterDefinition def = plugin.getTownsfolkCharacterCatalog().byId(id);
            String name = def != null && def.getDisplayName() != null && !def.getDisplayName().isBlank() ? def.getDisplayName().trim() : id;
            String portrait = def != null ? NpcPortraitProvider.portraitPathForTownsfolk(def) : NpcPortraitProvider.portraitPathForRoleId("");
            String label = resident ? "here" : elsewhere ? place.kind().name().toLowerCase(Locale.ROOT) : houseQuest != null ? "visitor" : "town";
            out.add(new Candidate(id, name, portrait, level, label, resident, houseQuest != null, why));
        }
        out.sort((a, b) -> a.resident() != b.resident() ? (a.resident() ? -1 : 1)
            : a.houseQuest() != b.houseQuest() ? (a.houseQuest() ? -1 : 1)
            : a.skill() != b.skill() ? Integer.compare(b.skill(), a.skill())
            : a.name().compareToIgnoreCase(b.name()));
        return out;
    }

    /** The answer to a change on the resident page. */
    public record Change(boolean ok, @Nonnull Message message) {}

    /**
     * Makes a townsfolk a resident of the outpost (a bed in the fort, a posting there: they leave town and arrive
     * by the portal burst), or sends a resident home to town.
     */
    @Nonnull
    public static Change setResident(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost,
        @Nonnull String characterId, boolean on
    ) {
        if (!LandmarksFeature.enabled()) {
            return new Change(false, OutpostClaimService.text("refuse.feature_off"));
        }
        PlotInstance plot = OutpostRepairService.plotOf(town, outpost);
        OutpostPlan plan = OutpostRepairService.planOf(world, outpost);
        boolean settlement = plan != null && plan.purchaseGold() > 0;
        if (!outpost.isRepaired() || (!settlement && (plot == null || plot.getState() != PlotInstanceState.COMPLETE))) {
            return new Change(false, OutpostClaimService.text("page.notice.repair_first"));
        }
        Candidate who = null;
        for (Candidate c : candidates(world, plugin, town, outpost)) {
            if (c.characterId().equalsIgnoreCase(characterId)) {
                who = c;
            }
        }
        if (who == null) {
            return new Change(false, text("unknown"));
        }
        if (on == who.resident()) {
            return new Change(true, text(on ? "joined" : "left").param("name", who.name()));
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Store<EntityStore> store = world.getEntityStore().getStore();
        String key = Postings.townsfolkKey(who.characterId());
        int beds = beds(world, plugin, town, outpost);
        if (!on) {
            // The bed may still be held under an older entity of theirs (one the posting has since replaced).
            Set<UUID> theirs = new HashSet<>();
            UUID entity = entityOf(world, town, who.characterId());
            if (entity != null) {
                theirs.add(entity);
            }
            NpcPosting posting = town.findPosting(key);
            if (posting != null) {
                if (posting.getEntityUuid() != null) {
                    theirs.add(posting.getEntityUuid());
                }
                theirs.addAll(posting.getTombstones());
            }
            for (Bed bp : bedPlots(world, plugin, town, outpost)) {
                for (int i = 0; i < bp.count(); i++) {
                    UUID held = bp.plot().getHomeResidentAt(i);
                    if (held != null && theirs.contains(held)) {
                        HouseResidentAssignment.assignOutpostResident(town, bp.plot().getPlotId(), i, bp.count(), null, tm, world,
                            store, plugin.getConstructionCatalog());
                    }
                }
            }
            PostingReconciler.AssignResult reassigned = PostingEngine.assign(world, plugin, town, key, PostingPlace.TOWN, PostingDuty.RESIDENT);
            if (reassigned != PostingReconciler.AssignResult.OK && reassigned != PostingReconciler.AssignResult.UNCHANGED) {
                return new Change(false, text("unknown"));
            }
            tm.updateTown(town);
            TownSaveCoordinator.requestImmediateSave(tm);
            LOG.atInfo().log("Outpost %s: %s went home to town (residents now %s)", outpost, key, residentKeys(town, outpost));
            return new Change(true, text("left").param("name", who.name()));
        }
        if (who.why() != null) {
            return new Change(false, text("refuse." + who.why().name().toLowerCase(Locale.ROOT))
                .param("name", who.name()).param("beds", Integer.toString(beds)));
        }
        UUID entity = entityOf(world, town, who.characterId());
        if (settlement) {
            // An existing village has no construction plot. Its resident postings occupy the available beds.
            PostingReconciler.AssignResult result = PostingEngine.assign(world, plugin, town, key,
                PostingPlace.outpost(outpost.id()), PostingDuty.RESIDENT);
            if (result != PostingReconciler.AssignResult.OK && result != PostingReconciler.AssignResult.UNCHANGED) {
                return new Change(false, text("unknown"));
            }
            tm.updateTown(town);
            TownSaveCoordinator.requestImmediateSave(tm);
            return new Change(true, text("joined").param("name", who.name()));
        }
        int slot = -1;
        // The fort's beds first, then the houses in the ring (design 13.2: their beds feed the outpost's residents).
        for (Bed bp : bedPlots(world, plugin, town, outpost)) {
            for (int i = 0; i < bp.count() && slot < 0; i++) {
                UUID held = bp.plot().getHomeResidentAt(i);
                if (held == null || isStaleResident(town, outpost, held)) {
                    slot = i;
                    plot = bp.plot();
                }
            }
            if (slot >= 0) {
                break;
            }
        }
        if (entity == null || slot < 0) {
            return new Change(false, text("refuse.beds_full").param("name", who.name()).param("beds", Integer.toString(beds)));
        }
        int plotBeds = bedsOn(world, plugin, town, outpost, plot);
        QuestDefinition houseQuest = houseQuestFor(plugin, town, entity);
        HouseResidentAssignment.Outcome outcome = HouseResidentAssignment.assignOutpostResident(
            town, plot.getPlotId(), slot, plotBeds, entity, tm, world, store, plugin.getConstructionCatalog());
        if (!outcome.changed()) {
            return new Change(false, text("refuse.outcome." + outcome.name().toLowerCase(Locale.ROOT)).param("name", who.name()));
        }
        PostingReconciler.AssignResult result =
            PostingEngine.assign(world, plugin, town, key, PostingPlace.outpost(outpost.id()), PostingDuty.RESIDENT);
        if (result != PostingReconciler.AssignResult.OK && result != PostingReconciler.AssignResult.UNCHANGED) {
            // Never a bed without the posting: give the bed back.
            HouseResidentAssignment.assignOutpostResident(town, plot.getPlotId(), slot, plotBeds, null, tm, world, store,
                plugin.getConstructionCatalog());
            LOG.atWarning().log("Outpost %s: posting %s as a resident was refused (%s); bed %d given back", outpost, key, result, slot);
            return new Change(false, text("unknown"));
        }
        // Only now that the bed and the posting both hold: a visitor whose house quest is open is housed by the bed,
        // so the steps toward a house in town are set aside and the bed step is written down.
        if (houseQuest != null && town.hasQuestActive(AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK)) {
            int marked = OutpostHousing.markStepsABedReplaces(houseQuest, town, AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK);
            completeAssignStep(houseQuest, town);
            LOG.atInfo().log("Outpost %s: %s is housed by an outpost bed for %s (%d steps toward a town house set aside)",
                outpost, key, AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK, marked);
        }
        outpost.production();
        tm.updateTown(town);
        TownSaveCoordinator.requestImmediateSave(tm);
        LOG.atInfo().log("Outpost %s: %s is a resident in bed %d of %d on plot %s (%d beds in all; residents now %s)", outpost,
            key, slot + 1, plotBeds, plot.getPlotId(), beds, residentKeys(town, outpost));
        return new Change(true, text("joined").param("name", who.name()));
    }

    /** The bed step of an outpost-housed visitor's quest, written down at once (the bed is the proof). */
    private static void completeAssignStep(@Nonnull QuestDefinition def, @Nonnull TownRecord town) {
        for (QuestObjective o : def.objectivesOrEmpty()) {
            if (o.kind() != null && OutpostHousing.ASSIGN.equalsIgnoreCase(o.kind().trim()) && o.id() != null) {
                town.completeQuestObjective(AetherhavenConstants.QUEST_HOUSE_TOWNSFOLK, o.id());
            }
        }
    }

    /** A bed holder no resident posting here answers to any more (an NPC sent home by other means). */
    private static boolean isStaleResident(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nonnull UUID held) {
        Map<String, NpcPosting> postings = town.getPostingsOrNull();
        if (postings != null) {
            for (NpcPosting p : postings.values()) {
                if (p.getDuty() == PostingDuty.RESIDENT && p.getPlace() != null && p.getPlace().kind() == PostingPlace.Kind.OUTPOST
                    && outpost.id().equalsIgnoreCase(p.getPlace().id())
                    && (held.equals(p.getEntityUuid()) || p.isTombstoned(held))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** A resident of an outpost was given a house in town: the outpost posting ends and they go home. */
    public static void onHousedInTown(@Nonnull World world, @Nonnull TownRecord town, @Nonnull UUID residentUuid) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Map<String, NpcPosting> postings = town.getPostingsOrNull();
        if (plugin == null || postings == null) {
            return;
        }
        for (NpcPosting p : new ArrayList<>(postings.values())) {
            if (p.getDuty() == PostingDuty.RESIDENT && p.getPlace() != null && p.getPlace().kind() == PostingPlace.Kind.OUTPOST
                && (residentUuid.equals(p.getEntityUuid()) || p.isTombstoned(residentUuid))) {
                PostingEngine.assign(world, plugin, town, p.getNpcKey(), PostingPlace.TOWN, PostingDuty.RESIDENT);
                LOG.atInfo().log("Outpost resident %s was given a house in town and went home", p.getNpcKey());
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // The specialty

    /** Sets the outpost's specialty from its plan's list. Changing it later costs a day of output (design 12.3). */
    @Nonnull
    public static Change chooseSpecialty(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost,
        @Nonnull String specialtyId
    ) {
        if (!outpost.isRepaired()) {
            return new Change(false, OutpostClaimService.text("page.notice.repair_first"));
        }
        OutpostProduction.Specialty chosen = null;
        for (OutpostProduction.Specialty s : choices(world, outpost)) {
            if (s.id().equalsIgnoreCase(specialtyId)) {
                chosen = s;
            }
        }
        if (chosen == null) {
            return new Change(false, text("specialty.not_here"));
        }
        long now = gameNow(world);
        OutpostRecord.Production p = outpost.production();
        // What was made so far is counted under the old specialty first.
        count(world, plugin, town, outpost);
        boolean wasSet = p.specialty != null;
        if (!OutpostProduction.choose(p, chosen.id(), now)) {
            return new Change(true, text("specialty.same").param("specialty", text("specialty." + chosen.id())));
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        tm.updateTown(town);
        TownSaveCoordinator.requestImmediateSave(tm);
        runtime(outpost).shownState = "?";
        LOG.atInfo().log("Outpost %s: specialty is now %s%s", outpost, chosen.id(), wasSet ? " (a day without output)" : "");
        return new Change(true, text(wasSet ? "specialty.changed" : "specialty.set").param("specialty", text("specialty." + chosen.id())));
    }

    // ------------------------------------------------------------------------------------------------------------
    // Counting, the crib and the dawn carry

    static long gameNow(@Nonnull World world) {
        WorldTimeResource time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        return time == null || time.getGameTime() == null ? 0L : time.getGameTime().getEpochSecond();
    }

    static int maxStack(@Nonnull String itemId) {
        Item item = Item.getAssetMap().getAsset(itemId);
        return item == null ? 64 : Math.max(1, item.getMaxStack());
    }

    /** What a count of this outpost needs to know about its world. */
    @Nonnull
    static OutpostProduction.Conditions conditions(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost,
        @Nullable OutpostProduction.Specialty s
    ) {
        Runtime rt = runtime(outpost);
        if (!rt.zoneKnown) {
            rt.zone = ProductionResourceZoneAffinity.resolveAdventureZoneOrSkip(world, outpost.centreX(), outpost.centreZ());
            rt.zoneKnown = true;
        }
        double mismatch = plugin.getConfig().get().getProductionZoneMismatchTimeMultiplier();
        CharterSpecialization charter = town.getCharterSpecializationEnum();
        double charterMul = s != null && s.charter() != null && charter != null && charter.id().equalsIgnoreCase(s.charter()) ? 2.0 : 1.0;
        boolean member = TownEconomyPresence.hasMemberHere(world.getEntityStore().getStore(), town);
        return new OutpostProduction.Conditions(member, rt.zone, mismatch, charterMul,
            OutpostProductionCatalog.get().stacksPerResident(), OutpostResidentsService::maxStack);
    }

    /** Counts production up to now. */
    @Nonnull
    public static OutpostProduction.Step count(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        OutpostRecord.Production p = outpost.production();
        OutpostProduction.Specialty s = specialtyOf(world, outpost);
        List<OutpostProduction.Resident> residents = residents(town, outpost, s);
        return OutpostProduction.advance(p, s, residents, gameNow(world), conditions(world, plugin, town, outpost, s));
    }

    /** Stacks the stockpile holds and can hold. */
    public static int[] stacks(@Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        OutpostRecord.Production p = outpost.productionOrNull();
        int used = p == null ? 0 : OutpostProduction.stacksUsed(p.stock, OutpostResidentsService::maxStack);
        int cap = OutpostProduction.capacity(residentKeys(town, outpost).size(), OutpostProductionCatalog.get().stacksPerResident());
        return new int[] {used, cap};
    }

    /** Runs about once a second for a world. Does nothing, at once, for a world whose towns have no repaired outpost. */
    public static void tick(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        if (!LandmarksFeature.enabled()) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(world);
        if (tm == null || world.getEntityStore() == null) {
            return;
        }
        for (TownRecord town : tm.allTowns()) {
            List<OutpostRecord> outposts = town.peekOutposts();
            if (outposts == null || !world.getName().equals(town.getWorldName())) {
                continue;
            }
            for (OutpostRecord outpost : new ArrayList<>(outposts)) {
                if (!outpost.isRepaired()) {
                    continue;
                }
                try {
                    tickOne(world, plugin, tm, town, outpost);
                } catch (RuntimeException e) {
                    LOG.atWarning().withCause(e).log("Outpost production tick failed for %s", outpost);
                }
            }
        }
    }

    private static void tickOne(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownManager tm, @Nonnull TownRecord town,
        @Nonnull OutpostRecord outpost
    ) {
        Runtime rt = runtime(outpost);
        long nowMs = System.currentTimeMillis();
        if (nowMs - rt.checkedSettlersAtMs >= 10_000L) {
            rt.checkedSettlersAtMs = nowMs;
            SettlementOutpostResidents.reconcileNearby(world, plugin, town, outpost);
        }
        boolean changed = false;
        if (nowMs - rt.countedAtMs >= COUNT_EVERY_MS) {
            rt.countedAtMs = nowMs;
            OutpostRecord.Production p = outpost.production();
            OutpostProduction.Step step = count(world, plugin, town, outpost);
            if (step.made() > 0) {
                changed = true;
                LOG.atInfo().log("Outpost %s made %d goods in %d work seconds (stock now %s%s)", outpost, step.made(),
                    step.workSeconds(), p.stock(), step.full() ? ", full" : "");
            }
            if (OutpostProduction.dawnCame(p, gameNow(world))) {
                changed |= carryHome(world, plugin, town, outpost) >= 0;
            }
        }
        Vector3i cell = stockpileCell(town, outpost);
        boolean loaded = cell != null && ChunkSectionBlockUtil.isChunkInMemory(world, cell.x, cell.z);
        if (loaded) {
            if (!rt.wasLoaded) {
                // The footprint has just loaded: the crib catches up with everything counted while it was away.
                rt.shownState = "?";
                OutpostRecord.Production p = outpost.productionOrNull();
                LOG.atInfo().log("Outpost %s stockpile loaded: catch up shows %d goods (%s)", outpost,
                    p == null ? 0 : p.total(), p == null ? "{}" : p.stock());
            }
            syncCrib(world, town, outpost, cell);
        }
        rt.wasLoaded = loaded;
        if (changed) {
            tm.updateTown(town);
            rt.savedAtMs = nowMs;
        } else if (nowMs - rt.savedAtMs > SAVE_EVERY_MS) {
            tm.markDirty(town);
            rt.savedAtMs = nowMs;
        }
    }

    /** The block state the crib should show now. */
    @Nullable
    static String wantedState(@Nonnull World world, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        int cap = stacks(town, outpost)[1];
        OutpostProduction.Specialty spec = specialtyOf(world, outpost);
        String look = spec != null ? spec.look() : lookOfStock(outpost);
        return OutpostProduction.stateFor(look, OutpostProduction.fill(filled(outpost), Math.max(cap, 1)));
    }

    /** Room the goods fill, in stacks (see {@link OutpostProduction#stacksFilled}). */
    public static double filled(@Nonnull OutpostRecord outpost) {
        OutpostRecord.Production p = outpost.productionOrNull();
        return p == null ? 0.0 : OutpostProduction.stacksFilled(p.stock, OutpostResidentsService::maxStack);
    }

    /** The look of what lies in the crib when no specialty is chosen any more: the specialty most of it came from. */
    @Nullable
    private static String lookOfStock(@Nonnull OutpostRecord outpost) {
        OutpostRecord.Production p = outpost.productionOrNull();
        if (p == null || p.stock == null) {
            return null;
        }
        for (OutpostProduction.Specialty s : OutpostProductionCatalog.get().specialties().values()) {
            for (OutpostProduction.Line line : s.table(0)) {
                if (p.stock.getOrDefault(line.item(), 0) > 0) {
                    return s.look();
                }
            }
        }
        return null;
    }

    /**
     * Puts the crib's look right, and sets a crib down in a fort that was repaired before stockpiles existed. Never
     * writes over anything but air.
     */
    static void syncCrib(@Nonnull World world, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nonnull Vector3i cell) {
        Runtime rt = runtime(outpost);
        String wanted = wantedState(world, town, outpost);
        String key = wanted == null ? "" : wanted;
        // The block itself is read every time: a crib somebody broke is set down again at once.
        BlockType current = ChunkSectionBlockUtil.blockType(world, cell.x, cell.y, cell.z);
        // A stage paste puts the plain crib back under a remembered look, so the block must still show it too.
        if (key.equals(rt.shownState) && (isStockpile(current) ? showsState(current, wanted) : rt.cribWarned)) {
            return;
        }
        if (!isStockpile(current)) {
            boolean air = current == null || current.getId() == null || "Empty".equals(current.getId());
            if (!air) {
                if (!rt.cribWarned) {
                    rt.cribWarned = true;
                    LOG.atWarning().log("Outpost %s: the stockpile's cell %s holds %s; the crib is not set down over it",
                        outpost, cell, current.getId());
                }
                rt.shownState = key;
                return;
            }
            ChunkSectionBlockUtil.setBlockByKey(world, cell.x, cell.y, cell.z, STOCKPILE_BLOCK, 0, 0);
            current = ChunkSectionBlockUtil.blockType(world, cell.x, cell.y, cell.z);
            LOG.atInfo().log("Outpost %s: a stockpile crib was set down at %s", outpost, cell);
            if (!isStockpile(current)) {
                return;
            }
        }
        String state = wanted == null ? StateData.NULL_STATE_ID : wanted;
        BlockType target = current.getBlockForState(state);
        if (target != null && !target.getId().equals(current.getId())) {
            Ref<ChunkStore> section = ChunkSectionBlockUtil.sectionRefAt(world, cell.x, cell.y, cell.z);
            if (section == null) {
                return;
            }
            BlockOperations.setBlockInteractionState(world.getChunkStore(), section, cell.x, cell.y, cell.z, current, state, false);
            LOG.atInfo().log("Outpost %s: stockpile at %s now shows %s", outpost, cell, wanted == null ? "empty" : wanted);
        }
        rt.shownState = key;
    }

    /** True when the crib block already has the wanted look (null: the plain, empty one), or has no such look. */
    private static boolean showsState(@Nonnull BlockType crib, @Nullable String wanted) {
        BlockType target = crib.getBlockForState(wanted == null ? StateData.NULL_STATE_ID : wanted);
        return target == null || target.getId().equals(crib.getId());
    }

    /**
     * The dawn carry (design 12.4): if the town has a Warehouse, the stockpile's goods are moved into its output
     * store, abstractly; no courier walks. What does not fit stays in the crib. The residents' town hears of it.
     *
     * @return goods carried, or -1 when the town has no Warehouse
     */
    public static int carryHome(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        OutpostRecord.Production p = outpost.production();
        if (!town.hasCompletePlotWithConstruction(plugin.getConstructionCatalog(), com.hexvane.aetherhaven.construction.SiteSalvage.WAREHOUSE)) {
            LOG.atInfo().log("Outpost %s: dawn came; the town has no Warehouse, so the goods stay in the stockpile (%s)", outpost, p.stock());
            return -1;
        }
        int moved = 0;
        var warehouse = town.getWarehouse();
        for (Map.Entry<String, Integer> e : new ArrayList<>(p.stock().entrySet())) {
            int left = e.getValue();
            int per = maxStack(e.getKey());
            while (left > 0) {
                int n = Math.min(left, per);
                if (!warehouse.acceptCompletedOutput(new ItemStack(e.getKey(), n))) {
                    break;
                }
                left -= n;
                moved += n;
            }
            if (left <= 0) {
                p.stock().remove(e.getKey());
            } else {
                p.stock().put(e.getKey(), left);
            }
        }
        p.lastCarried = moved;
        p.lastCarriedDay = p.dawnDay;
        runtime(outpost).shownState = "?";
        LOG.atInfo().log("Outpost %s: at dawn residents carried %d goods to the Warehouse (left in the stockpile: %s)",
            outpost, moved, p.stock());
        if (moved > 0) {
            Vector3i cell = stockpileCell(town, outpost);
            if (cell != null && ChunkSectionBlockUtil.isChunkInMemory(world, cell.x, cell.z)) {
                TouristPortalTickService.playPortalBurst(world, world.getEntityStore().getStore(), new Vector3i(cell.x, cell.y + 1, cell.z));
            }
            Message line = text("carried").param("count", Integer.toString(moved)).param("name", OutpostRepairService.outpostName(world, outpost));
            for (PlayerRef player : world.getPlayerRefs()) {
                if (town.hasMemberOrOwner(player.getUuid())) {
                    player.sendMessage(line);
                }
            }
        }
        return moved;
    }

    /**
     * A member takes goods from the crib into their bag (members with the right to open containers). The rest stays.
     *
     * @return goods taken, or -1 when the player may not
     */
    public static int take(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull UUID playerUuid, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        if (!town.playerCanOpenContainers(playerUuid)) {
            return -1;
        }
        count(world, plugin, town, outpost);
        CombinedItemContainer bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
        OutpostRecord.Production p = outpost.productionOrNull();
        if (bag == null || p == null || p.stock == null) {
            return 0;
        }
        int taken = 0;
        for (Map.Entry<String, Integer> e : new ArrayList<>(p.stock.entrySet())) {
            int left = e.getValue();
            while (left > 0) {
                int n = Math.min(left, maxStack(e.getKey()));
                ItemStackTransaction tx = bag.addItemStack(new ItemStack(e.getKey(), n));
                ItemStack rest = tx.getRemainder();
                int notAdded = !tx.succeeded() ? n : ItemStack.isEmpty(rest) ? 0 : rest.getQuantity();
                left -= n - notAdded;
                taken += n - notAdded;
                if (notAdded > 0) {
                    break;
                }
            }
            if (left <= 0) {
                p.stock.remove(e.getKey());
            } else {
                p.stock.put(e.getKey(), left);
            }
        }
        if (taken > 0) {
            runtime(outpost).shownState = "?";
            AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).updateTown(town);
            LOG.atInfo().log("Outpost %s: a member took %d goods from the stockpile (left %s)", outpost, taken, p.stock);
        }
        return taken;
    }

    /**
     * The outpost is given up: residents go home through the portal and the stockpile's goods go back with the
     * repair's refund (to the player who lowered it, or a crate by the standard). Called first by
     * {@link OutpostRepairService#onAbandon}.
     */
    public static void onAbandon(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost
    ) {
        for (String key : residentKeys(town, outpost)) {
            PostingEngine.assign(world, plugin, town, key, PostingPlace.TOWN, PostingDuty.RESIDENT);
        }
        OutpostRecord.Production p = outpost.productionOrNull();
        if (p != null && p.stock != null && !p.stock.isEmpty()) {
            OutpostRecord.Repair r = outpost.repair();
            if (r.owedItems == null) {
                r.owedItems = new LinkedHashMap<>();
            }
            p.stock.forEach((k, v) -> r.owedItems.merge(k, v, Integer::sum));
            LOG.atInfo().log("Outpost %s given up: stockpile goods %s go back with the refund", outpost, p.stock);
            p.stock.clear();
        }
        RUNTIME.remove(outpost.id());
    }

    /** One line for admin commands and logs. */
    @Nonnull
    public static String describe(@Nonnull World world, @Nonnull TownRecord town, @Nonnull OutpostRecord outpost) {
        OutpostRecord.Production p = outpost.productionOrNull();
        int[] s = stacks(town, outpost);
        Vector3i cell = stockpileCell(town, outpost);
        String block = cell == null ? "no cell" : !ChunkSectionBlockUtil.isChunkInMemory(world, cell.x, cell.z) ? "not loaded"
            : String.valueOf(ChunkSectionBlockUtil.blockType(world, cell.x, cell.y, cell.z) == null ? "Empty"
                : ChunkSectionBlockUtil.blockType(world, cell.x, cell.y, cell.z).getId());
        return "outpost " + outpost.id() + " repaired=" + outpost.isRepaired() + " specialty=" + (p == null ? null : p.specialty)
            + " residents=" + residentKeys(town, outpost) + " stacks=" + s[0] + "/" + s[1]
            + " stock=" + (p == null ? "{}" : p.stock()) + " part=" + (p == null ? "{}" : p.part())
            + " cursor=" + (p == null ? null : p.cursor) + " now=" + gameNow(world) + " idleUntil=" + (p == null ? null : p.idleUntil)
            + " dawnDay=" + (p == null ? null : p.dawnDay) + " lastCarried=" + (p == null ? null : p.lastCarried)
            + " zone=" + runtime(outpost).zone + " crib=" + (cell == null ? "-" : cell.x + "," + cell.y + "," + cell.z) + " block=" + block;
    }
}
