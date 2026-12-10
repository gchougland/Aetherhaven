package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.landmark.OutpostPlan;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.PlayerUiStyle;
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
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The page a raised Town Standard opens (design 10.0): what the repair needs, with deposited and needed counts, a
 * button to deposit from the bag, the crew, and lowering the standard. The resident, specialty, stockpile and upgrade
 * rows are shown but refused until the outpost is repaired; after that they are plainly marked as still to come.
 *
 * <p><b>For the residents stage.</b> Each of the four rows is one entry of {@link #ROWS}; a later stage gives a row
 * its own page by registering an opener with {@link #setRowOpener}. A row with no opener stays a labelled stub.
 */
public final class OutpostStandardPage extends AetherhavenInteractiveCustomUIPage<OutpostStandardPage.PageData> {
    /** The four outpost rows, in order. Ids are the element name prefixes in {@code OutpostStandardPage.ui}. */
    public static final List<String> ROWS = List.of("Residents", "Specialty", "Stockpile", "Upgrade");
    private static final String[] ROW_ICONS = {"UI/Custom/blocks.png", "UI/Custom/pickaxe.png", "UI/Custom/crate.png", "UI/Custom/hammer.png"};
    private static final String LOCKED_ICON = "UI/Custom/padlock.png";
    static final long CONFIRM_MS = 15_000L;
    private static final String MATERIAL_ROWS = "#MaterialsScroll #MaterialRows";

    /** Opens the page of one outpost row for a player once the outpost is repaired. */
    @FunctionalInterface
    public interface RowOpener {
        void open(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull UUID townId, @Nonnull String outpostId);
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, RowOpener> OPENERS = new java.util.concurrent.ConcurrentHashMap<>();

    /** A later stage plugs the real page of a row in here ({@code row} is one of {@link #ROWS}). */
    public static void setRowOpener(@Nonnull String row, @Nullable RowOpener opener) {
        if (opener == null) {
            OPENERS.remove(row);
        } else {
            OPENERS.put(row, opener);
        }
    }

    @Nonnull
    private final UUID townId;
    @Nonnull
    private final String outpostId;
    private final boolean diamond;
    private boolean templateAppended;
    private long lowerAskedAtMs;
    @Nullable
    private Message notice;

    public OutpostStandardPage(@Nonnull PlayerRef playerRef, @Nonnull UUID townId, @Nonnull String outpostId) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, PageData.CODEC);
        var styles = PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(playerRef);
        this.townId = townId;
        this.outpostId = outpostId;
    }

    /** Opens the page for a player. World thread. */
    public static void open(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull UUID townId, @Nonnull String outpostId,
        @Nullable Message notice
    ) {
        Player player = store.getComponent(ref, Player.getComponentType());
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (player == null || playerRef == null) {
            return;
        }
        OutpostStandardPage page = new OutpostStandardPage(playerRef, townId, outpostId);
        page.notice = notice;
        player.getPageManager().openCustomPage(ref, store, page);
    }

    @Nonnull
    private static Message text(@Nonnull String key) {
        return OutpostClaimService.text("page." + key);
    }

    @Nullable
    static OutpostRecord find(@Nullable TownRecord town, @Nonnull String outpostId) {
        List<OutpostRecord> outposts = town == null ? null : town.peekOutposts();
        if (outposts != null) {
            for (OutpostRecord o : outposts) {
                if (o.id().equalsIgnoreCase(outpostId)) {
                    return o;
                }
            }
        }
        return null;
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder c, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store
    ) {
        if (!templateAppended) {
            c.append(diamond ? "Aetherhaven/OutpostStandardPage_Diamond.ui" : "Aetherhaven/OutpostStandardPage.ui");
            templateAppended = true;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = store.getExternalData().getWorld();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        OutpostRecord outpost = find(town, outpostId);
        if (plugin == null || town == null || outpost == null) {
            close();
            return;
        }
        // The crew's job: the repair, then an upgrade or a building in the ring (design 13). The same section shows it.
        OutpostRepairService.Job job = OutpostRepairService.jobOf(town, outpost);
        PlotInstance plot = job == null ? OutpostRepairService.plotOf(town, outpost) : job.plot();
        OutpostRecord.Repair r = job == null ? outpost.repair() : job.progress();
        boolean repaired = outpost.isRepaired();
        boolean busy = job != null && plot.getState() != PlotInstanceState.COMPLETE;
        var landmark = OutpostRepairService.landmarkOf(world, outpost);
        var type = landmark == null ? null : Landmarks.typeOf(landmark);
        var plan = type == null ? null : type.outpost();
        boolean purchased = plan != null && plan.purchaseGold() > 0;
        boolean restoredTemple = repaired && type != null && type.hasTag("forgotten_temple");
        boolean working = busy && plot.getState() == PlotInstanceState.ASSEMBLING;
        UUID viewer = playerRef.getUuid();

        c.set("#OutpostTitle.TextSpans", text("title"));
        c.set("#OutpostName.TextSpans", OutpostRepairService.outpostName(world, outpost));
        String state = purchased ? "settlement" : restoredTemple ? "temple" : outpost.stage().toLowerCase(Locale.ROOT);
        c.set("#OutpostState.TextSpans", text("state." + state)
            .param("town", town.getDisplayName()));

        // ---- the crew's work: repair, upgrade or a building in the ring ----
        String stageTo = job != null && job.isUpgrade() ? job.work().toStage.toLowerCase(Locale.ROOT) : null;
        c.set("#RepairHeading.TextSpans", job == null || job.isRepair() ? text("repair.heading")
            : job.isUpgrade() ? OutpostClaimService.text("upgrade.heading").param("stage", OutpostClaimService.text("stage." + stageTo))
            : OutpostClaimService.text("building.heading"));
        OutpostRepairService.Blocker blocker = !busy ? null : OutpostRepairService.blocker(world, plugin, town, outpost);
        Message status;
        if (notice != null) {
            status = notice;
        } else if (repaired && !busy) {
            status = text(restoredTemple ? "temple.shrine" : "repair.status.done");
        } else if (working) {
            status = text("repair.status.working").param("done", Integer.toString(Math.min(r.spent, r.workTotal)))
                .param("total", Integer.toString(r.workTotal));
        } else if (blocker == null) {
            status = text("repair.status.ready");
        } else {
            status = text("repair.status." + blocker.name().toLowerCase(Locale.ROOT));
        }
        c.set("#RepairStatus.TextSpans", status);
        double progress = !busy ? 1.0 : r.workTotal <= 0 ? 0.0 : Math.clamp((double) r.spent / r.workTotal, 0.0, 1.0);
        c.set("#RepairProgress.Value", (float) (working || !busy ? progress : 0.0));

        c.clear(MATERIAL_ROWS);
        List<MaterialRequirement> lines = !busy ? List.of() : OutpostRepairService.requirements(world, town, outpost);
        int missingLines = 0;
        for (int i = 0; i < lines.size(); i++) {
            MaterialRequirement line = lines.get(i);
            int have = Math.min(line.getCount(), PlotMaterialDepositService.depositedCount(plot, line));
            boolean ok = have >= line.getCount();
            missingLines += ok ? 0 : 1;
            c.append(MATERIAL_ROWS, diamond ? "Aetherhaven/OutpostMaterialRow_Diamond.ui" : "Aetherhaven/OutpostMaterialRow.ui");
            String row = MATERIAL_ROWS + "[" + i + "]";
            // The picture the plot construction page uses: an item's icon, or the icon of a kind for "any wood".
            String picture = com.hexvane.aetherhaven.ui.UiMaterialIcons.assetPathFor(line);
            if (picture != null && !picture.isBlank()) {
                c.set(row + " #MaterialImage.AssetPath", picture);
            }
            c.set(row + " #MaterialName.TextSpans", Message.raw(UiMaterialLabels.displayLabelFor(line)));
            c.set(row + " #MaterialBar.Value", (float) (line.getCount() <= 0 ? 1.0 : (double) have / line.getCount()));
            c.set(row + " #MaterialCount.TextSpans", Message.raw(have + " / " + line.getCount()));
            c.set(row + " #SubmitMaterial.Visible", true);
            c.set(row + " #SubmitMaterial.Disabled", ok);
            c.set(row + " #SubmitMaterial.TextSpans", text("button.submit"));
            e.addEventBinding(CustomUIEventBindingType.Activating, row + " #SubmitMaterial",
                new EventData().append("Action", "SubmitMaterial").append("Row", OutpostRepairService.lineKey(line)), false);
            c.set(row + " #MaterialCount.Style.TextColor", ok ? "#d8ccb8" : "#c98a84");
        }
        c.set("#MaterialsHeading.TextSpans", !busy ? text("materials.none")
            : lines.isEmpty() ? text("materials.counting")
            : text("materials.heading").param("missing", Integer.toString(missingLines)).param("lines", Integer.toString(lines.size())));

        List<OutpostRepair.Worker> crew = OutpostRepairService.workers(plugin, town, outpost);
        int cap = OutpostRepair.crewCap(outpost.stage());
        c.set("#CrewLine.TextSpans", !busy ? text("crew.line.done")
            : crew.isEmpty() ? text("crew.line.none").param("cap", Integer.toString(cap))
            : text("crew.line").param("count", Integer.toString(crew.size())).param("cap", Integer.toString(cap))
                .param("rate", String.format(Locale.ROOT, "%.2f", OutpostRepair.crewRate(crew))));
        c.set("#DepositButton.TextSpans", text("button.deposit"));
        c.set("#CrewButton.TextSpans", text("button.crew"));
        boolean canDeposit = busy && OutpostRepairService.bagHasWanted(world, store, ref, town, outpost);
        c.set("#DepositButton.Disabled", !canDeposit);
        c.set("#CrewButton.Disabled", !busy);
        if (purchased && !busy) {
            c.set("#RepairHeading.TextSpans", text("settlement.heading"));
            c.set("#RepairStatus.TextSpans", notice != null ? notice : text("settlement.status"));
            c.set("#MaterialsHeading.TextSpans", text("settlement.households")
                .param("residents", OutpostResidentsService.residentKeys(town, outpost).size())
                .param("beds", OutpostResidentsService.beds(world, plugin, town, outpost)));
        }
        if (purchased) {
            c.set("#RepairProgress.Visible", busy);
            c.set("#MaterialsScroll.Visible", busy);
            c.set("#CrewLine.Visible", busy);
            c.set("#RepairButtons.Visible", busy);
        }
        e.addEventBinding(CustomUIEventBindingType.Activating, "#DepositButton", new EventData().append("Action", "Deposit"), false);
        e.addEventBinding(CustomUIEventBindingType.Activating, "#CrewButton", new EventData().append("Action", "Crew"), false);

        // ---- the outpost rows ----
        if (diamond) {
            c.set("#LockedNote.Visible", !repaired);
            c.set("#LockedNote.TextSpans", text("row.locked"));
        }
        c.set("#OutpostHeading.TextSpans", text("outpost.heading"));
        for (int i = 0; i < ROWS.size(); i++) {
            String id = ROWS.get(i);
            boolean available = hasFacility(plan, id);
            c.set("#" + id + "Row.Visible", available);
            if (!available) {
                continue;
            }
            boolean ready = repaired && OPENERS.containsKey(id);
            c.set("#" + id + "Name.TextSpans", text("row." + id.toLowerCase(Locale.ROOT)));
            c.set("#" + id + "Note.TextSpans", !repaired ? text("row.locked") : ready ? text("row.open") : text("row.coming"));
            if (diamond) {
                c.set("#" + id + "Note.Visible", repaired);
                c.set("#" + id + "Row.Disabled", !ready || !repaired);
            }
            c.set("#" + id + "Icon.AssetPath", repaired ? ROW_ICONS[i] : LOCKED_ICON);
            e.addEventBinding(CustomUIEventBindingType.Activating, "#" + id + "Row",
                new EventData().append("Action", "Row").append("Row", id), false);
        }

        // ---- lowering ----
        boolean owner = town.isOwner(viewer);
        boolean asking = owner && System.currentTimeMillis() - lowerAskedAtMs <= CONFIRM_MS;
        c.set("#LowerNote.TextSpans", !owner ? text("lower.not_owner").param("town", town.getDisplayName())
            : asking ? text("lower.asking") : text("lower.note"));
        c.set("#LowerButton.TextSpans", asking ? text("button.lower_confirm") : text("button.lower"));
        c.set("#LowerButton.Disabled", !owner);
        e.addEventBinding(CustomUIEventBindingType.Activating, "#LowerButton", new EventData().append("Action", "Lower"), false);
    }

    private void refresh(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder ev = new UIEventBuilder();
        build(ref, cmd, ev, store);
        sendUpdate(cmd, ev, false);
    }

    private static boolean hasFacility(@Nullable OutpostPlan plan, String row) {
        if (plan == null) return false;
        return switch (row) {
            case "Upgrade" -> plan.stages().size() > 1;
            case "Specialty", "Stockpile" -> plan.product() != null || !plan.specialties().isEmpty();
            case "Residents" -> plan.purchaseGold() > 0 || plan.beds() > 0 || plan.stages().stream().anyMatch(stage -> stage.beds() > 0);
            default -> false;
        };
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PageData data) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = store.getExternalData().getWorld();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        OutpostRecord outpost = find(town, outpostId);
        UUID viewer = playerRef.getUuid();
        if (plugin == null || town == null || outpost == null || data.action == null || !town.hasMemberOrOwner(viewer)) {
            close();
            return;
        }
        notice = null;
        switch (data.action) {
            case "Deposit", "SubmitMaterial" -> {
                lowerAskedAtMs = 0L;
                int taken = "Deposit".equals(data.action)
                    ? OutpostRepairService.deposit(world, plugin, store, ref, town, outpost)
                    : data.row == null ? 0 : OutpostRepairService.deposit(world, plugin, store, ref, town, outpost, data.row);
                notice = taken > 0 ? text("notice.deposited").param("count", Integer.toString(taken)) : text("notice.nothing_wanted");
                refresh(ref, store);
            }
            case "Crew" -> {
                if (OutpostRepairService.jobOf(town, outpost) == null) {
                    refresh(ref, store);
                    return;
                }
                Player player = store.getComponent(ref, Player.getComponentType());
                if (player != null) {
                    player.getPageManager().openCustomPage(ref, store, new OutpostCrewPage(playerRef, townId, outpostId));
                }
            }
            case "Row" -> {
                lowerAskedAtMs = 0L;
                if (data.row == null || !hasFacility(OutpostRepairService.planOf(world, outpost), data.row)) {
                    refresh(ref, store);
                    return;
                }
                RowOpener opener = data.row == null ? null : OPENERS.get(data.row);
                if (!outpost.isRepaired()) {
                    // Nothing else until it is repaired (design 10.0).
                    notice = text("notice.repair_first");
                    refresh(ref, store);
                } else if (opener != null) {
                    opener.open(ref, store, townId, outpostId);
                } else {
                    notice = text("notice.coming");
                    refresh(ref, store);
                }
            }
            case "Lower" -> {
                if (!town.isOwner(viewer)) {
                    refresh(ref, store);
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - lowerAskedAtMs > CONFIRM_MS) {
                    // Giving up land is not undone: the first press only asks.
                    lowerAskedAtMs = now;
                    refresh(ref, store);
                    return;
                }
                int[] at = outpost.standardPos();
                if (at == null) {
                    close();
                    return;
                }
                OutpostClaimService.Outcome outcome =
                    OutpostClaimService.lowerByPlayer(world, plugin, store, ref, viewer, at[0], at[1], at[2], false);
                playerRef.sendMessage(outcome.message());
                close();
            }
            default -> refresh(ref, store);
        }
    }

    public static final class PageData {
        public static final BuilderCodec<PageData> CODEC = BuilderCodec.builder(PageData.class, PageData::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action)
            .add()
            .append(new KeyedCodec<>("Row", Codec.STRING), (d, v) -> d.row = v, d -> d.row)
            .add()
            .build();

        @Nullable
        private String action;
        @Nullable
        private String row;
    }
}
