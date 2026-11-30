package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.PlotInstanceState;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * The floating list above a raised standard (design 10.1): one floating line per material, stacked, each with its
 * deposited and needed counts, and a first line saying where the repair stands. It exists only while the standard is
 * loaded and a member of the town is within {@link OutpostRepair#LIST_RADIUS} blocks, and only members receive it
 * ({@link OutpostListLabelEntity}). One line per entity, because whether the client breaks one nameplate into
 * several lines is not established (spike S10).
 */
public final class OutpostFloatingList {
    /** Lines shown at most; the rest are summed in a last "and N more" line. */
    static final int MAX_LINES = 7;
    private static final double BASE_Y = 2.6;
    private static final double LINE_STEP = 0.3;
    private static final float ANCHOR_SCALE = 0.001f;

    private static final class Shown {
        List<String> text = List.of();
        final List<Ref<EntityStore>> lines = new ArrayList<>();
    }

    private static final ConcurrentHashMap<String, Shown> SHOWN = new ConcurrentHashMap<>();

    private OutpostFloatingList() {}

    /** Forces the lines to be made again at the next update (after a deposit or a placed block). */
    static void invalidate(@Nonnull String outpostId) {
        Shown s = SHOWN.get(outpostId);
        if (s != null) {
            s.text = List.of();
        }
    }

    static void remove(@Nonnull String outpostId) {
        Shown s = SHOWN.remove(outpostId);
        if (s != null) {
            clear(s);
        }
    }

    private static void clear(@Nonnull Shown s) {
        for (Ref<EntityStore> ref : s.lines) {
            if (ref != null && ref.isValid()) {
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
        }
        s.lines.clear();
    }

    /** The lines as text, top first. Empty when there is nothing to list. */
    @Nonnull
    public static List<String> lines(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town,
        @Nonnull OutpostRecord outpost, @Nonnull PlotInstance plot
    ) {
        List<String> out = new ArrayList<>();
        OutpostRepairService.Job job = OutpostRepairService.jobOf(town, outpost);
        OutpostRecord.Repair r = job == null ? outpost.repair() : job.progress();
        String what = job == null || job.isRepair() ? "Repair" : job.isUpgrade() ? "Upgrade" : "Building";
        if (plot.getState() == PlotInstanceState.ASSEMBLING) {
            int percent = r.workTotal <= 0 ? 100 : (int) Math.floor(100.0 * Math.min(r.spent, r.workTotal) / r.workTotal);
            out.add(String.format(Locale.ROOT, "%s under way: %d%%  (%d of %d blocks)", what, percent, r.spent, r.workTotal));
            return out;
        }
        OutpostRepairService.Blocker blocker = OutpostRepairService.blocker(world, plugin, town, outpost);
        out.add(switch (blocker == null ? OutpostRepairService.Blocker.CREW : blocker) {
            case NO_PLANS -> "This outpost cannot be repaired yet";
            case NOT_LOADED -> what + ": counting what is needed";
            case KEYSTONE -> what + ": bring a Ruin Keystone";
            case MATERIALS -> what + ": bring these materials";
            case CREW -> what + ": assign a crew at the standard";
        });
        List<MaterialRequirement> lines = OutpostRepairService.requirements(world, town, outpost);
        int shown = 0;
        int hidden = 0;
        for (MaterialRequirement line : lines) {
            int have = Math.min(line.getCount(), PlotMaterialDepositService.depositedCount(plot, line));
            if (have >= line.getCount()) {
                continue;
            }
            if (shown >= MAX_LINES) {
                hidden++;
                continue;
            }
            out.add(UiMaterialLabels.displayLabelFor(line) + "  " + have + " / " + line.getCount());
            shown++;
        }
        if (hidden > 0) {
            out.add("and " + hidden + " more");
        }
        return out;
    }

    static void update(
        @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store,
        @Nonnull TownRecord town, @Nonnull OutpostRecord outpost, @Nonnull PlotInstance plot, boolean loaded
    ) {
        int[] at = outpost.standardPos();
        boolean memberNear = false;
        if (loaded && at != null) {
            double r2 = OutpostRepair.LIST_RADIUS * OutpostRepair.LIST_RADIUS;
            for (PlayerRef player : world.getPlayerRefs()) {
                Transform t = player.getTransform();
                if (t != null && town.hasMemberOrOwner(player.getUuid())
                    && t.getPosition().distanceSquared(at[0] + 0.5, at[1] + 0.5, at[2] + 0.5) <= r2) {
                    memberNear = true;
                    break;
                }
            }
        }
        if (!memberNear) {
            remove(outpost.id());
            return;
        }
        Shown s = SHOWN.computeIfAbsent(outpost.id(), k -> new Shown());
        List<String> text = lines(world, plugin, town, outpost, plot);
        boolean alive = s.lines.size() == text.size();
        for (Ref<EntityStore> ref : s.lines) {
            alive &= ref != null && ref.isValid();
        }
        if (alive && text.equals(s.text)) {
            return;
        }
        clear(s);
        s.text = text;
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(AetherhavenConstants.MODEL_ASSET_BUILDING_MARKER);
        if (asset == null) {
            return;
        }
        Model anchor = Model.createScaledModel(asset, ANCHOR_SCALE);
        for (int i = 0; i < text.size(); i++) {
            double y = at[1] + BASE_Y + (text.size() - 1 - i) * LINE_STEP;
            OutpostListLabelEntity entity = new OutpostListLabelEntity();
            entity.loadIntoWorld(world);
            entity.setTownId(town.getTownId());
            entity.unloadFromWorld();
            Holder<EntityStore> holder = entity.toHolder();
            if (holder.getComponent(NetworkId.getComponentType()) == null) {
                holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
            }
            holder.putComponent(TransformComponent.getComponentType(),
                new TransformComponent(new Vector3d(at[0] + 0.5, y, at[2] + 0.5), new Rotation3f(0f, 0f, 0f)));
            holder.ensureComponent(Intangible.getComponentType());
            holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
            holder.putComponent(ModelComponent.getComponentType(), new ModelComponent(anchor));
            holder.putComponent(Nameplate.getComponentType(), new Nameplate(text.get(i)));
            holder.putComponent(DisplayNameComponent.getComponentType(), new DisplayNameComponent(Message.raw(text.get(i))));
            holder.ensureComponent(UUIDComponent.getComponentType());
            Ref<EntityStore> ref = store.addEntity(holder, AddReason.SPAWN);
            if (ref != null) {
                s.lines.add(ref);
            }
        }
    }

    /** What is floating now, for the admin command: the text of each line, top first. */
    @Nonnull
    static List<String> shown(@Nonnull String outpostId) {
        Shown s = SHOWN.get(outpostId);
        return s == null ? List.of() : s.text;
    }

    static int liveLines(@Nonnull String outpostId) {
        Shown s = SHOWN.get(outpostId);
        int n = 0;
        if (s != null) {
            for (Ref<EntityStore> ref : s.lines) {
                n += ref != null && ref.isValid() ? 1 : 0;
            }
        }
        return n;
    }
}
