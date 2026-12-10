package com.hexvane.aetherhaven.tenancy;

import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hexvane.aetherhaven.plot.PlotBlockRotationUtil;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Where a display fixture shows its stock (design A.2): one copy of the listed item per item left, up to the display's
 * number of places, or a Sold out card once a rented shop's last copy has sold. Null means "show it the old way" (one
 * copy above the plain Shop Spot), so every shop that has no fixture layout is unchanged.
 */
public final class TenancyDisplays {
    /**
     * What a display shows.
     *
     * @param rotations extra [pitch, yaw, roll] of each copy (an entry may be null), or null for none
     */
    public record Plan(@Nonnull List<Vector3d> places, float scale, boolean soldOut, @Nullable List<double[]> rotations, List<Float> copyScales) {
        public Plan(@Nonnull List<Vector3d> places, float scale, boolean soldOut) {
            this(places, scale, soldOut, null, List.of());
        }

        /** The extra turn of copy {@code i}, or null. */
        @Nullable
        public double[] rotation(int i) {
            return rotations == null || i < 0 || i >= rotations.size() ? null : rotations.get(i);
        }
    }

    private TenancyDisplays() {}

    @Nullable
    public static Plan plan(@Nonnull World world, @Nonnull ShopSpotRecord record, @Nullable TownRecord town) {
        Vector3i at = record.getBlockPosition();
        BlockType block = ChunkSectionBlockUtil.blockType(world, at.x, at.y, at.z);
        ShopFixtureCatalog.Fixture fixture = block == null ? null : ShopFixtureCatalog.get(block.getId());
        if (fixture == null) {
            return null;
        }
        Rotation yaw = PlotBlockRotationUtil.readBlockYaw(world, at);
        if (!record.hasStock()) {
            ShopLease lease = TenancyService.leaseOf(town, record.getPlotId());
            boolean card = record.fixtureOwner() == record && record.isPlayerControlled() && lease != null && lease.hasTenant()
                && record.slots().stream().noneMatch(ShopSpotRecord::hasStock)
                && record.slots().stream().anyMatch(ShopSpotRecord::isSoldOut);
            return card ? new Plan(List.of(place(at, yaw, fixture.soldOut())), 1f, true) : new Plan(List.of(), 1f, false);
        }
        List<Vector3d> places = new ArrayList<>();
        var slots = record.fixtureOwner().slots();
        List<Integer> indices = fixture.copyIndices(slots.indexOf(record));
        List<double[]> turns = new ArrayList<>();
        List<Float> scales = new ArrayList<>();
        for (int i = 0; i < Math.min(record.getStock(), indices.size()); i++) {
            var copy = ShopDisplayFit.fit(fixture, indices.get(i), record.getItemId());
            places.add(place(at, yaw, copy.offset()));
            turns.add(copy.rotation());
            scales.add(copy.entityScale());
        }
        return new Plan(places, scales.isEmpty() ? 1f : scales.getFirst(), false, turns, scales);
    }

    static double[] rotationFor(ShopFixtureCatalog.Fixture fixture, int index, @Nullable String item) {
        boolean upright = item != null && (item.startsWith("Potion_") || item.startsWith("CozyBugs_Jar_")
            || item.equals("CozyBugs_Glass_Jar"));
        return upright ? null : fixture.rotation(index);
    }

    /** The world places of the copies a stock shows on this fixture at this block and facing. Pure. */
    @Nonnull
    public static List<Vector3d> places(@Nonnull Vector3i at, @Nonnull Rotation yaw, @Nonnull ShopFixtureCatalog.Fixture fixture, int stock) {
        int n = ShopFixtureCatalog.copiesFor(stock, fixture.positions());
        List<Vector3d> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(place(at, yaw, fixture.copies().get(i)));
        }
        return out;
    }

    /** A fixture-local offset (blocks, default facing) at this block, turned with it. */
    @Nonnull
    public static Vector3d place(@Nonnull Vector3i block, @Nonnull Rotation yaw, @Nonnull double[] offset) {
        Vector3d d = new Vector3d(offset[0], offset[1], offset[2]);
        PrefabRotation.fromRotation(yaw).rotate(d);
        return d.add(block.x + 0.5, block.y, block.z + 0.5);
    }
}
