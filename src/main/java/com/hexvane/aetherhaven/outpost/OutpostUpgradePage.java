package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.landmark.OutpostPlan;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hexvane.aetherhaven.ui.UiMaterialIcons;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The upgrade page behind the standard's Upgrade row (design 13): the stage the outpost stands at beside the next one,
 * each with its picture, what changes (ring, beds, crew, buildings in the ring), the gold and the bill, and the button
 * that starts it. Once started, the work shows on the standard's page like the repair did: deposit, crew, progress.
 */
public final class OutpostUpgradePage extends AetherhavenInteractiveCustomUIPage<OutpostUpgradePage.PageData> {
    static final String BILL_ROWS = "#BillScroll #BillRows";
    /** Stage pictures: one per stage, drawn from a stage prefab (the UI atlas budget allows three small ones). */
    static final String PICTURE = "UI/Custom/Aetherhaven/Outposts/Stage_%s.png";

    @Nonnull
    private final UUID townId;
    @Nonnull
    private final String outpostId;
    private final boolean diamond;
    private boolean templateAppended;
    @Nullable
    private Message notice;

    public OutpostUpgradePage(@Nonnull PlayerRef playerRef, @Nonnull UUID townId, @Nonnull String outpostId) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, PageData.CODEC);
        var styles = PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(playerRef);
        this.townId = townId;
        this.outpostId = outpostId;
    }

    /** Opens the page for a player. World thread. */
    public static void open(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull UUID townId, @Nonnull String outpostId) {
        Player player = store.getComponent(ref, Player.getComponentType());
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (player != null && playerRef != null) {
            player.getPageManager().openCustomPage(ref, store, new OutpostUpgradePage(playerRef, townId, outpostId));
        }
    }

    @Nonnull
    private static Message text(@Nonnull String key) {
        return OutpostClaimService.text("upgrade.page." + key);
    }

    @Nonnull
    static Message stageName(@Nullable OutpostPlan.Stage stage) {
        return stage == null ? text("none") : OutpostClaimService.text("stage." + stage.id().toLowerCase(Locale.ROOT));
    }

    /** The picture of a stage: the camp's for the first stage. */
    @Nonnull
    static String picture(@Nullable OutpostPlan plan, @Nullable OutpostPlan.Stage stage) {
        String suffix = stage == null || plan == null || plan.stages().indexOf(stage) <= 0 ? "Camp"
            : Character.toUpperCase(stage.id().charAt(0)) + stage.id().substring(1).toLowerCase(Locale.ROOT);
        return String.format(Locale.ROOT, PICTURE, suffix);
    }

    /** The stage's bill as material lines for the rows. */
    @Nonnull
    static List<MaterialRequirement> bill(@Nullable OutpostPlan.Stage stage) {
        List<MaterialRequirement> out = new ArrayList<>();
        if (stage != null) {
            for (OutpostPlan.Material m : stage.materials()) {
                out.add(m.item().startsWith("resource:")
                    ? MaterialRequirement.ofResourceType(m.item().substring("resource:".length()), m.count())
                    : MaterialRequirement.ofItem(m.item(), m.count()));
            }
        }
        return out;
    }

    @Nonnull
    private static Message kinds(@Nullable OutpostPlan.Stage stage) {
        if (stage != null) {
            for (String k : stage.plotKinds()) {
                if (OutpostUpgrade.BUILT_PLOT_KINDS.contains(k.toLowerCase(Locale.ROOT))) {
                    return text("plots.houses");
                }
            }
        }
        return text("plots.none");
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder c, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store) {
        if (!templateAppended) {
            c.append(diamond ? "Aetherhaven/OutpostUpgradePage_Diamond.ui" : "Aetherhaven/OutpostUpgradePage.ui");
            templateAppended = true;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = store.getExternalData().getWorld();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        OutpostRecord outpost = OutpostStandardPage.find(town, outpostId);
        OutpostPlan plan = outpost == null ? null : OutpostRepairService.planOf(world, outpost);
        OutpostUpgradeService.Preview v = plugin == null || town == null || outpost == null ? null
            : OutpostUpgradeService.preview(world, plugin, store, ref, town, outpost, playerRef.getUuid());
        if (v == null) {
            close();
            return;
        }
        c.set("#UpgradeTitle.TextSpans", text("title"));
        c.set("#UpgradeOutpostName.TextSpans", OutpostRepairService.outpostName(world, outpost));
        c.set("#UpgradeOutpostState.TextSpans", OutpostClaimService.text("page.state." + outpost.stage().toLowerCase(Locale.ROOT))
            .param("town", town.getDisplayName()));

        // ---- the two stages ----
        c.set("#NowLabel.TextSpans", text("now"));
        c.set("#NowName.TextSpans", stageName(v.current()));
        c.set("#NowPicture.AssetPath", picture(plan, v.current()));
        c.set("#NextLabel.TextSpans", v.running() != null ? text("building") : text("next"));
        c.set("#NextName.TextSpans", v.next() == null ? text("last") : stageName(v.next()));
        c.set("#NextPicture.AssetPath", picture(plan, v.next() == null ? v.current() : v.next()));

        // ---- what changes, with a picture on every row ----
        boolean last = v.next() == null;
        c.set("#ChangesHeading.TextSpans", text(last ? "changes.last" : "changes"));
        c.set("#RingName.TextSpans", text("ring"));
        c.set("#RingNow.TextSpans", text("blocks").param("count", Integer.toString(v.radiusNow())));
        c.set("#RingNext.TextSpans", last ? Message.raw("-") : text("blocks").param("count", Integer.toString(v.radiusNext())));
        c.set("#BedsName.TextSpans", text("beds"));
        c.set("#BedsNow.TextSpans", Message.raw(Integer.toString(v.bedsNow())));
        c.set("#BedsNext.TextSpans", Message.raw(last ? "-" : Integer.toString(v.bedsNext())));
        c.set("#CrewName.TextSpans", text("crew"));
        c.set("#CrewNow.TextSpans", Message.raw(Integer.toString(OutpostRepair.crewCap(outpost.stage()))));
        c.set("#CrewNext.TextSpans", Message.raw(last ? "-" : Integer.toString(v.crewCapNext())));
        c.set("#PlotsName.TextSpans", text("plots"));
        c.set("#PlotsNow.TextSpans", kinds(v.current()));
        c.set("#PlotsNext.TextSpans", last ? Message.raw("-") : kinds(v.next()));

        // ---- cost ----
        c.set("#CostHeading.TextSpans", text("cost"));
        c.set("#GoldName.TextSpans", text("gold"));
        int gold = v.next() == null ? 0 : v.next().gold();
        c.set("#GoldCount.TextSpans", v.running() != null ? text("gold.paid") : text("gold.count").param("gold", Integer.toString(gold)).param("have", Long.toString(v.goldAvailable())));
        c.set("#GoldCount.Style.TextColor", v.running() != null || v.goldAvailable() >= gold ? "#d8ccb8" : "#c98a84");
        List<MaterialRequirement> lines = bill(v.next());
        c.set("#BillHeading.TextSpans", text(lines.isEmpty() ? "bill.none" : "bill"));
        c.clear(BILL_ROWS);
        for (int i = 0; i < lines.size(); i++) {
            MaterialRequirement line = lines.get(i);
            c.append(BILL_ROWS, diamond ? "Aetherhaven/OutpostMaterialRow_Diamond.ui" : "Aetherhaven/OutpostMaterialRow.ui");
            String row = BILL_ROWS + "[" + i + "]";
            String icon = UiMaterialIcons.assetPathFor(line);
            if (icon != null && !icon.isBlank()) {
                c.set(row + " #MaterialImage.AssetPath", icon);
            }
            c.set(row + " #MaterialName.TextSpans", Message.raw(UiMaterialLabels.displayLabelFor(line)));
            c.set(row + " #MaterialBar.Visible", false);
            c.set(row + " #MaterialCount.TextSpans", Message.raw(Integer.toString(line.getCount())));
            c.set(row + " #MaterialCount.Style.TextColor", "#d8ccb8");
        }

        // ---- the button ----
        OutpostUpgrade.Decision d = v.decision();
        Message status;
        if (notice != null) {
            status = notice;
        } else if (v.running() != null) {
            status = text("status.running").param("stage", stageName(v.next()));
        } else if (d.ok()) {
            status = text("status.ready").param("stage", stageName(v.next())).param("radius", Integer.toString(v.radiusNext()));
        } else {
            status = OutpostUpgradeService.refusalMessage(d, v.next());
        }
        c.set("#UpgradeStatus.TextSpans", status);
        if (diamond) {
            c.set("#StandardButton.TextSpans", text("button.standard"));
            c.set("#StartButton.Visible", !last && v.running() == null);
            c.set("#CostPanel.Visible", !last);
            e.addEventBinding(CustomUIEventBindingType.Activating, "#StandardButton", new EventData().append("Action", "Standard"), false);
        }
        c.set("#StartButton.TextSpans", v.running() != null ? text("button.standard") : text("button.start").param("stage", stageName(v.next())));
        c.set("#StartButton.Disabled", v.running() == null && !d.ok());
        e.addEventBinding(CustomUIEventBindingType.Activating, "#StartButton", new EventData().append("Action", v.running() != null ? "Standard" : "Start"), false);
    }

    private void refresh(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder ev = new UIEventBuilder();
        build(ref, cmd, ev, store);
        sendUpdate(cmd, ev, false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PageData data) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = store.getExternalData().getWorld();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        OutpostRecord outpost = OutpostStandardPage.find(town, outpostId);
        if (plugin == null || town == null || outpost == null || data.action == null || !town.hasMemberOrOwner(playerRef.getUuid())) {
            close();
            return;
        }
        notice = null;
        switch (data.action) {
            case "Start" -> {
                OutpostUpgradeService.Outcome outcome = OutpostUpgradeService.start(world, plugin, store, ref, town, outpost, playerRef.getUuid());
                if (outcome.ok()) {
                    // The work now lives on the standard's page: materials, the crew and the progress.
                    OutpostStandardPage.open(ref, store, townId, outpostId, outcome.message());
                    return;
                }
                notice = outcome.message();
                refresh(ref, store);
            }
            case "Standard" -> OutpostStandardPage.open(ref, store, townId, outpostId, null);
            default -> refresh(ref, store);
        }
    }

    public static final class PageData {
        public static final BuilderCodec<PageData> CODEC = BuilderCodec.builder(PageData.class, PageData::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action)
            .add()
            .build();

        @Nullable
        private String action;
    }
}
