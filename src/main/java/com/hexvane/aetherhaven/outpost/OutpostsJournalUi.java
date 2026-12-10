package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarkType;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkSkill;
import com.hexvane.aetherhaven.townsfolk.data.SettlementResidentIdentity;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The journal's Outposts tab: every outpost of the town in a list, and for the chosen one its specialty and who lives
 * there, the same choices as the outpost's own residents page. The stockpile is shown but never handed out here: goods
 * are collected at the outpost itself (or carried to the Warehouse at dawn).
 */
public final class OutpostsJournalUi {
    private static final String PAGE = "#OutpostsPage";
    private static final String ROWS = PAGE + " #OutpostRows";
    private static final String SPECIALTIES = PAGE + " #DetailSpecialtyRows";
    private static final String PEOPLE = PAGE + " #DetailPeopleRows";

    public static final String ACTION_SELECT = "OutpostsSelect";
    public static final String ACTION_SPECIALTY = "OutpostsSpecialty";
    public static final String ACTION_TICK = "OutpostsTick";

    private OutpostsJournalUi() {}

    /** What the tab remembers between builds: the chosen outpost and the last notice. */
    public static final class State {
        @Nullable
        public String selected;
        @Nullable
        public Message notice;
    }

    @Nonnull
    static Message text(@Nonnull String key) {
        return OutpostClaimService.text("journal." + key);
    }

    @Nonnull
    private static Message residents(@Nonnull String key) {
        return OutpostClaimService.text("residentspage." + key);
    }

    private enum Kind { SETTLEMENT, TEMPLE, REPAIRED, RUIN }

    @Nonnull
    private static Kind kindOf(@Nonnull World world, @Nonnull OutpostRecord outpost) {
        var landmark = OutpostRepairService.landmarkOf(world, outpost);
        LandmarkType type = landmark == null ? null : Landmarks.typeOf(landmark);
        var plan = type == null ? null : type.outpost();
        if (plan != null && plan.purchaseGold() > 0) {
            return Kind.SETTLEMENT;
        }
        if (!outpost.isRepaired()) {
            return Kind.RUIN;
        }
        return type != null && type.hasTag("forgotten_temple") ? Kind.TEMPLE : Kind.REPAIRED;
    }

    @Nonnull
    private static String markerOf(@Nonnull Kind kind) {
        return "UI/WorldMap/MapMarkers/Aetherhaven_Landmark_" + switch (kind) {
            case SETTLEMENT -> "Homestead";
            case RUIN -> "Ruin";
            default -> "Outpost";
        } + ".png";
    }

    /**
     * Fills the tab. World thread. A null town (no town yet, or not a member) shows the empty line. The tab's layout is
     * part of each journal document (QuestJournal.ui and its Diamond copy), so only the rows are appended here.
     */
    public static void build(
        @Nonnull UICommandBuilder c, @Nonnull UIEventBuilder e, @Nullable TownRecord town, @Nullable AetherhavenPlugin plugin,
        @Nonnull World world, @Nullable UUID viewer, boolean diamond, @Nonnull State state
    ) {
        c.set(PAGE + " #OutpostListHeading.TextSpans", text("heading"));
        c.set(PAGE + " #OutpostListIntro.TextSpans", text("intro"));
        c.clear(ROWS);

        boolean member = town != null && viewer != null && town.hasMemberOrOwner(viewer);
        List<OutpostRecord> outposts = !member || plugin == null || town.peekOutposts() == null ? List.of() : town.peekOutposts();
        c.set(PAGE + " #OutpostListEmpty.Visible", outposts.isEmpty());
        c.set(PAGE + " #OutpostListEmpty.TextSpans", text("empty"));
        c.set(PAGE + " #OutpostDetail.Visible", !outposts.isEmpty());
        if (outposts.isEmpty()) {
            return;
        }

        OutpostRecord chosen = null;
        for (OutpostRecord o : outposts) {
            if (o.id().equalsIgnoreCase(state.selected == null ? "" : state.selected)) {
                chosen = o;
            }
        }
        if (chosen == null) {
            chosen = outposts.get(0);
            state.selected = chosen.id();
            state.notice = null;
        }

        // ---- the list ----
        for (int i = 0; i < outposts.size(); i++) {
            OutpostRecord o = outposts.get(i);
            Kind kind = kindOf(world, o);
            c.append(ROWS, diamond ? "Aetherhaven/OutpostsJournalRow_Diamond.ui" : "Aetherhaven/OutpostsJournalRow.ui");
            String row = ROWS + "[" + i + "]";
            c.set(row + " #RowIcon.AssetPath", markerOf(kind));
            c.set(row + " #RowName.TextSpans", OutpostRepairService.outpostName(world, o));
            c.set(row + " #Picked.Visible", o == chosen);
            OutpostProduction.Specialty specialty = kind == Kind.RUIN ? null : OutpostResidentsService.specialtyOf(world, o);
            if (kind == Kind.RUIN) {
                c.set(row + " #RowState.TextSpans", text("row.ruin"));
                c.set(row + " #RowWork.TextSpans", text("row.work.ruin"));
            } else {
                String used = Integer.toString(OutpostResidentsService.residentKeys(town, o).size());
                String beds = Integer.toString(OutpostResidentsService.beds(world, plugin, town, o));
                Message stateLine = switch (kind) {
                    case SETTLEMENT -> text("row.settlement");
                    case TEMPLE -> text("row.temple");
                    default -> text("row.stage").param("stage", OutpostClaimService.text("stage." + o.stage().toLowerCase(Locale.ROOT)));
                };
                c.set(row + " #RowState.TextSpans", stateLine.param("used", used).param("beds", beds));
                c.set(row + " #RowWork.TextSpans", specialty != null
                    ? text("row.work").param("specialty", residents("specialty." + specialty.id()))
                        .param("count", Integer.toString(o.production().total()))
                    : OutpostResidentsService.choices(world, o).isEmpty() ? text("row.work.residents").param("used", used)
                    : text("row.work.none"));
            }
            if (specialty != null) {
                c.set(row + " #RowSpecialtyItem.ItemId", specialty.icon());
            } else {
                c.set(row + " #RowSpecialtyItem.Visible", false);
            }
            e.addEventBinding(CustomUIEventBindingType.Activating, row,
                new EventData().append("Action", ACTION_SELECT).append("OutpostId", o.id()), false);
        }

        // ---- the chosen outpost ----
        buildDetail(c, e, town, plugin, world, chosen, kindOf(world, chosen), diamond, state.notice);
    }

    private static void buildDetail(
        @Nonnull UICommandBuilder c, @Nonnull UIEventBuilder e, @Nonnull TownRecord town, @Nonnull AetherhavenPlugin plugin,
        @Nonnull World world, @Nonnull OutpostRecord outpost, @Nonnull Kind kind, boolean diamond, @Nullable Message notice
    ) {
        c.set(PAGE + " #DetailName.TextSpans", OutpostRepairService.outpostName(world, outpost));
        String stateKey = switch (kind) {
            case SETTLEMENT -> "settlement";
            case TEMPLE -> "temple";
            case RUIN -> "ruin";
            default -> outpost.stage().toLowerCase(Locale.ROOT);
        };
        c.set(PAGE + " #DetailState.TextSpans", OutpostClaimService.text("page.state." + stateKey).param("town", town.getDisplayName()));
        c.set(PAGE + " #DetailNotice.TextSpans", notice != null ? notice : Message.raw(""));
        c.clear(SPECIALTIES);
        c.clear(PEOPLE);

        boolean ruin = kind == Kind.RUIN;
        c.set(PAGE + " #DetailLocked.Visible", ruin);
        c.set(PAGE + " #DetailLocked.TextSpans", text("locked"));
        c.set(PAGE + " #DetailPeopleHeading.Visible", !ruin);
        c.set(PAGE + " #DetailStock.Visible", !ruin);
        c.set(PAGE + " #DetailStockNote.Visible", !ruin);
        c.set(PAGE + " #DetailStockBar.Visible", !ruin);
        if (ruin) {
            c.set(PAGE + " #DetailBeds.TextSpans", Message.raw(""));
            c.set(PAGE + " #DetailSpecialty.Visible", false);
            return;
        }

        // The tab shows production as it stands now, as the outpost's own page does.
        OutpostResidentsService.count(world, plugin, town, outpost);
        OutpostProduction.Specialty specialty = OutpostResidentsService.specialtyOf(world, outpost);
        TownsfolkSkill skill = OutpostResidentsService.skillOf(specialty);
        int beds = OutpostResidentsService.beds(world, plugin, town, outpost);
        List<String> living = OutpostResidentsService.residentKeys(town, outpost);
        c.set(PAGE + " #DetailBeds.TextSpans", text("beds").param("used", Integer.toString(living.size()))
            .param("beds", Integer.toString(beds)));

        // ---- specialty ----
        List<OutpostProduction.Specialty> choices = OutpostResidentsService.choices(world, outpost);
        OutpostRecord.Production p = outpost.production();
        long now = OutpostResidentsService.gameNow(world);
        c.set(PAGE + " #DetailSpecialty.Visible", !choices.isEmpty());
        c.set(PAGE + " #DetailSpecialtyHeading.TextSpans", residents("specialty.heading"));
        for (int i = 0; i < choices.size(); i++) {
            OutpostProduction.Specialty s = choices.get(i);
            c.append(SPECIALTIES, diamond ? "Aetherhaven/OutpostsJournalSpecialty_Diamond.ui" : "Aetherhaven/OutpostsJournalSpecialty.ui");
            String row = SPECIALTIES + "[" + i + "]";
            boolean picked = specialty != null && specialty.id().equals(s.id());
            c.set(row + " #SpecialtyItem.ItemId", s.icon());
            c.set(row + " #Chosen.Visible", picked);
            c.set(row + " #SpecialtyName.TextSpans", residents("specialty." + s.id()));
            Message note;
            if (picked && p.idleUntil != null && p.idleUntil > now) {
                note = residents("specialty.note.settling");
            } else if (picked) {
                note = residents("specialty.note.chosen." + s.id());
            } else {
                note = specialty == null ? residents("specialty.note.pick." + s.id()) : residents("specialty.note.change");
            }
            c.set(row + " #SpecialtyNote.TextSpans", note);
            e.addEventBinding(CustomUIEventBindingType.Activating, row,
                new EventData().append("Action", ACTION_SPECIALTY).append("OutpostId", outpost.id()).append("Specialty", s.id()), false);
        }

        // ---- residents ----
        c.set(PAGE + " #DetailPeopleHeading.TextSpans", residents("people.heading"));
        List<OutpostResidentsService.Candidate> rows = OutpostResidentsService.candidates(world, plugin, town, outpost);
        for (int i = 0; i < rows.size(); i++) {
            OutpostResidentsService.Candidate who = rows.get(i);
            c.append(PEOPLE, diamond ? "Aetherhaven/OutpostResidentRow_Diamond.ui" : "Aetherhaven/OutpostsJournalResident.ui");
            String row = PEOPLE + "[" + i + "]";
            c.set(row + " #PersonPortrait.AssetPath", who.portrait());
            c.set(row + " #PersonName.TextSpans", Message.raw(who.name()));
            c.set(row + " #PersonPosting.TextSpans", residents("posting." + who.posting()));
            c.set(row + " #PersonWhy.TextSpans", who.why() != null
                ? residents("why." + who.why().name().toLowerCase(Locale.ROOT)).param("beds", Integer.toString(beds))
                : who.houseQuest() && !who.resident() ? residents("why.house_quest") : Message.raw(""));
            c.set(row + " #PersonSkillIcon.AssetPath", "UI/Custom/" + (skill == null ? "blocks.png" : skill.icon));
            c.set(row + " #PersonSkillLevel.TextSpans", skill == null ? residents("skill.none")
                : residents("skill").param("skill", Message.translation("aetherhaven_townsfolk_profile." + skill.id))
                    .param("level", Integer.toString(who.skill())));
            boolean kweebec = SettlementResidentIdentity.isKweebec(who.characterId());
            Message rate = residents("rate.none");
            if (specialty != null) {
                double hourly = OutpostProduction.workerRate(specialty, who.skill(), who.characterId());
                rate = kweebec && hourly == 0 ? residents("rate.kweebec_idle")
                    : residents(kweebec && "farming".equals(specialty.id()) ? "rate.kweebec_farm" : "rate")
                        .param("rate", String.format(Locale.ROOT, "%.1f", hourly));
            }
            c.set(row + " #PersonRate.TextSpans", rate);
            c.set(row + " #PersonCheck.Value", who.resident());
            c.set(row + " #PersonCheck.Disabled", !who.resident() && who.why() != null);
            e.addEventBinding(CustomUIEventBindingType.ValueChanged, row + " #PersonCheck",
                new EventData().append("Action", ACTION_TICK).append("OutpostId", outpost.id())
                    .append("Character", who.characterId()).append("@Ticked", row + " #PersonCheck.Value"), false);
        }
        c.set(PAGE + " #DetailLocked.Visible", rows.isEmpty());
        if (rows.isEmpty()) {
            c.set(PAGE + " #DetailLocked.TextSpans", residents("people.empty"));
        }

        // ---- stockpile: shown, never taken from here ----
        int cap = OutpostResidentsService.stacks(town, outpost)[1];
        double share = cap <= 0 ? 0.0 : Math.min(1.0, OutpostResidentsService.filled(outpost) / cap);
        int total = p.total();
        c.set(PAGE + " #DetailStock.TextSpans", total <= 0 && cap <= 0 ? text("stock.empty")
            : text("stock").param("count", Integer.toString(total))
                .param("percent", Integer.toString((int) Math.ceil(share * 100.0 - 1e-9))));
        boolean warehouse = town.hasCompletePlotWithConstruction(plugin.getConstructionCatalog(),
            com.hexvane.aetherhaven.construction.SiteSalvage.WAREHOUSE);
        c.set(PAGE + " #DetailStockNote.TextSpans", text(warehouse ? "stock.note.warehouse" : "stock.note"));
        c.set(PAGE + " #DetailStockBar.Value", (float) share);
    }

    /**
     * Applies a click on the tab and returns the notice to show, or null. Only members of the town change its outposts;
     * the stockpile has no action here on purpose.
     */
    @Nullable
    public static Message handle(
        @Nonnull World world, @Nullable AetherhavenPlugin plugin, @Nullable TownRecord town, @Nullable UUID viewer,
        @Nonnull State state, @Nonnull String action, @Nullable String outpostId, @Nullable String character,
        @Nullable Boolean ticked, @Nullable String specialty
    ) {
        if (ACTION_SELECT.equals(action)) {
            if (outpostId != null && !outpostId.equalsIgnoreCase(state.selected == null ? "" : state.selected)) {
                state.selected = outpostId;
                state.notice = null;
            }
            return state.notice;
        }
        if (plugin == null || town == null || viewer == null || outpostId == null) {
            return null;
        }
        if (!town.hasMemberOrOwner(viewer)) {
            return state.notice = text("denied");
        }
        OutpostRecord outpost = OutpostStandardPage.find(town, outpostId);
        if (outpost == null || !outpost.isRepaired()) {
            return state.notice = null;
        }
        state.selected = outpost.id();
        if (ACTION_TICK.equals(action) && character != null && ticked != null) {
            state.notice = OutpostResidentsService.setResident(world, plugin, town, outpost, character, ticked).message();
        } else if (ACTION_SPECIALTY.equals(action) && specialty != null) {
            state.notice = OutpostResidentsService.chooseSpecialty(world, plugin, town, outpost, specialty).message();
        }
        return state.notice;
    }

    public static boolean handles(@Nullable String action) {
        return ACTION_SELECT.equals(action) || ACTION_SPECIALTY.equals(action) || ACTION_TICK.equals(action);
    }
}
