package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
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
 * Where a display fixture shows its stock (design A.2): 1, 2 or 3 copies of the listed item as the stock grows, or a
 * Sold out card once a rented shop's last copy has sold. Null means "show it the old way" (one copy above the plain
 * Shop Spot), so every shop that has no fixture layout is unchanged.
 */
public final class TenancyDisplays {
    /** What a display shows. */
    public record Plan(@Nonnull List<Vector3d> places, float scale, boolean soldOut) {}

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
            boolean card = record.isSoldOut() && record.isPlayerControlled() && lease != null && lease.hasTenant();
            return card ? new Plan(List.of(place(at, yaw, fixture.soldOut())), 1f, true) : new Plan(List.of(), 1f, false);
        }
        int n = Math.min(fixture.copies().size(), ShopFixtureCatalog.copiesFor(record.getStock()));
        List<Vector3d> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(place(at, yaw, fixture.copies().get(i)));
        }
        return new Plan(out, fixture.scale(), false);
    }

    /** A fixture-local offset (blocks, facing north) at this block, turned with it. */
    @Nonnull
    static Vector3d place(@Nonnull Vector3i block, @Nonnull Rotation yaw, @Nonnull double[] offset) {
        Vector3i d = PrefabLocalOffset.rotate(yaw, (int) Math.round(offset[0] * 32), 0, (int) Math.round(offset[2] * 32));
        return new Vector3d(block.x + 0.5 + d.x / 32.0, block.y + offset[1], block.z + 0.5 + d.z / 32.0);
    }
}
