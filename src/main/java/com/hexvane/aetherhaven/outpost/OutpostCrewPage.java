package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hexvane.aetherhaven.workplace.BuildingOrders;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The crew page of an outpost repair (design 10.3): the town's townsfolk with portrait, name, building skill,
 * current posting and a tick box; below, the chosen crew's combined rate and the time left. Ticking posts the
 * townsfolk to the outpost (they leave and arrive by the portal burst); unticking sends them home.
 */
public final class OutpostCrewPage extends AetherhavenInteractiveCustomUIPage<OutpostCrewPage.PageData> {
    private static final String ROWS = "#CrewScroll #CrewRows";

    @Nonnull
    private final UUID townId;
    @Nonnull
    private final String outpostId;
    private final boolean diamond;
    private boolean templateAppended;
    @Nullable
    private Message notice;

    public OutpostCrewPage(@Nonnull PlayerRef playerRef, @Nonnull UUID townId, @Nonnull String outpostId) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, PageData.CODEC);
        var styles = PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(playerRef);
        this.townId = townId;
        this.outpostId = outpostId;
    }

    @Nonnull
    private static Message text(@Nonnull String key) {
        return OutpostClaimService.text("crewpage." + key);
    }

    /** "12 minutes", "3 hours": work time, said plainly. */
    @Nonnull
    static String plainTime(double seconds) {
        if (seconds < 90.0) {
            return Math.max(1, (int) Math.ceil(seconds)) + " seconds";
        }
        if (seconds < 5400.0) {
            return (int) Math.ceil(seconds / 60.0) + " minutes";
        }
        return String.format(Locale.ROOT, "%.1f hours", seconds / 3600.0);
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder c, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store
    ) {
        if (!templateAppended) {
            c.append(diamond ? "Aetherhaven/OutpostCrewPage_Diamond.ui" : "Aetherhaven/OutpostCrewPage.ui");
            templateAppended = true;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = store.getExternalData().getWorld();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        OutpostRecord outpost = OutpostStandardPage.find(town, outpostId);
        if (plugin == null || town == null || outpost == null) {
            close();
            return;
        }
        int cap = OutpostRepair.crewCap(outpost.stage());
        c.set("#CrewTitle.TextSpans", text("title"));
        c.set("#CrewIntro.TextSpans", notice != null ? notice : text("intro").param("cap", Integer.toString(cap)));
        c.clear(ROWS);
        List<OutpostRepairService.Candidate> rows = OutpostRepairService.candidates(world, plugin, town, outpost);
        for (int i = 0; i < rows.size(); i++) {
            OutpostRepairService.Candidate who = rows.get(i);
            c.append(ROWS, diamond ? "Aetherhaven/OutpostCrewRow_Diamond.ui" : "Aetherhaven/OutpostCrewRow.ui");
            String row = ROWS + "[" + i + "]";
            c.set(row + " #CrewPortrait.AssetPath", who.portrait());
            c.set(row + " #CrewName.TextSpans", Message.raw(who.name()));
            c.set(row + " #CrewPosting.TextSpans", text("posting." + who.posting()));
            c.set(row + " #CrewWhy.TextSpans", who.why() == null ? Message.raw("")
                : text("why." + who.why().name().toLowerCase(Locale.ROOT)).param("cap", Integer.toString(cap)));
            c.set(row + " #CrewSkillLevel.TextSpans", text("skill").param("level", Integer.toString(who.buildingSkill())));
            c.set(row + " #CrewSkillRate.TextSpans", text("pace").param("seconds",
                String.format(Locale.ROOT, "%.1f", BuildingOrders.duration(who.buildingSkill(), OutpostRepair.BENCH_TIER))));
            if (diamond) {
                c.set(row + " #OnCrew.Visible", who.onCrew());
            }
            c.set(row + " #CrewCheck.Value", who.onCrew());
            c.set(row + " #CrewCheck.Disabled", who.why() != null);
            e.addEventBinding(CustomUIEventBindingType.ValueChanged, row + " #CrewCheck",
                new EventData().append("Action", "Tick").append("Character", who.characterId())
                    .append("@Ticked", row + " #CrewCheck.Value"), false);
        }
        c.set("#CrewEmpty.Visible", rows.isEmpty());
        c.set("#CrewEmpty.TextSpans", text("empty"));

        List<OutpostRepair.Worker> crew = OutpostRepairService.workers(plugin, town, outpost);
        double rate = OutpostRepair.crewRate(crew);
        // The crew's numbers are those of its job now: the repair, an upgrade or a building in the ring.
        OutpostRepairService.Job job = OutpostRepairService.jobOf(town, outpost);
        OutpostRecord.Repair r = job == null ? outpost.repair() : job.progress();
        c.set("#SummaryCrew.TextSpans", text("summary.crew").param("count", Integer.toString(crew.size()))
            .param("cap", Integer.toString(cap)).param("rate", String.format(Locale.ROOT, "%.2f", rate)));
        double left = OutpostRepair.secondsToFinish(r.workTotal, r.earned, rate);
        c.set("#SummaryTime.TextSpans", crew.isEmpty() ? text("summary.none")
            : r.bill == null ? text("summary.counting")
            : text("summary.time").param("time", plainTime(left))
                .param("blocks", Integer.toString(Math.max(0, r.workTotal - (int) Math.floor(r.earned)))));
        c.set("#CrewDone.TextSpans", text("done"));
        e.addEventBinding(CustomUIEventBindingType.Activating, "#CrewDone", new EventData().append("Action", "Done"), false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PageData data) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = store.getExternalData().getWorld();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        OutpostRecord outpost = OutpostStandardPage.find(town, outpostId);
        if (plugin == null || town == null || outpost == null || data.action == null
            || !town.hasMemberOrOwner(playerRef.getUuid())) {
            close();
            return;
        }
        if ("Done".equals(data.action)) {
            OutpostStandardPage.open(ref, store, townId, outpostId, null);
            return;
        }
        if ("Tick".equals(data.action) && data.character != null && data.ticked != null) {
            notice = OutpostRepairService.setCrew(world, plugin, town, outpost, data.character, data.ticked).message();
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder ev = new UIEventBuilder();
        build(ref, cmd, ev, store);
        sendUpdate(cmd, ev, false);
    }

    public static final class PageData {
        public static final BuilderCodec<PageData> CODEC = BuilderCodec.builder(PageData.class, PageData::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action)
            .add()
            .append(new KeyedCodec<>("Character", Codec.STRING), (d, v) -> d.character = v, d -> d.character)
            .add()
            .append(new KeyedCodec<>("@Ticked", Codec.BOOLEAN), (d, v) -> d.ticked = v, d -> d.ticked)
            .add()
            .build();

        @Nullable
        private String action;
        @Nullable
        private String character;
        @Nullable
        private Boolean ticked;
    }
}
