package com.hexvane.aetherhaven.bridge;

import com.google.gson.annotations.SerializedName;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A confirmed bridge, saved on its plot: every block, fixed at the moment the player confirmed it, and its bill. The
 * plan is never worked out again from the world, because once its posts stand they read as ground and the plan would
 * change under the building wand.
 */
public final class BridgeSite {
    /** Cells as x, y, z, part ordinal, in world coordinates, in the plan's order (posts, deck, railing). */
    @SerializedName("cells")
    private int[] cells;
    @SerializedName("deckBlockId")
    private String deckBlockId;
    @SerializedName("railBlockId")
    private String railBlockId;
    @SerializedName("postBlockId")
    private String postBlockId;
    @SerializedName("alongZ")
    private boolean alongZ;
    @SerializedName("length")
    private int length;
    @SerializedName("resourceTypeId")
    private String resourceTypeId;
    @SerializedName("count")
    private int count;

    /** Who marked the bridge out: the one player who may take it down again before it is built. */
    @Nullable
    @SerializedName("markedBy")
    private String markedBy;

    public BridgeSite() {}

    @Nullable
    public java.util.UUID markedBy() {
        try {
            return markedBy == null ? null : java.util.UUID.fromString(markedBy);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    void setMarkedBy(@Nullable java.util.UUID player) {
        this.markedBy = player == null ? null : player.toString();
    }

    /** True when this player may take the unbuilt bridge down. */
    public boolean mayCancel(@Nullable java.util.UUID player) {
        return player != null && player.equals(markedBy());
    }

    BridgeSite(@Nonnull BridgePlan plan, @Nonnull BridgeStyle style, double costMultiplier) {
        List<BridgePlan.Cell> all = plan.cells();
        this.cells = new int[all.size() * 4];
        for (int i = 0; i < all.size(); i++) {
            BridgePlan.Cell cell = all.get(i);
            cells[i * 4] = cell.x();
            cells[i * 4 + 1] = cell.y();
            cells[i * 4 + 2] = cell.z();
            cells[i * 4 + 3] = cell.part().ordinal();
        }
        this.deckBlockId = style.deckBlockId();
        this.railBlockId = style.railBlockId();
        this.postBlockId = style.postBlockId();
        this.alongZ = plan.alongZ();
        this.length = plan.length();
        this.resourceTypeId = style.resourceTypeId();
        this.count = BridgeCost.count(all.size(), costMultiplier);
    }

    @Nonnull
    public List<BridgePlan.Cell> cells() {
        int[] raw = cells == null ? new int[0] : cells;
        BridgePlan.Part[] parts = BridgePlan.Part.values();
        List<BridgePlan.Cell> out = new ArrayList<>(raw.length / 4);
        for (int i = 0; i + 3 < raw.length; i += 4) {
            int part = raw[i + 3];
            if (part >= 0 && part < parts.length) {
                out.add(new BridgePlan.Cell(raw[i], raw[i + 1], raw[i + 2], parts[part]));
            }
        }
        return out;
    }

    @Nonnull
    public String blockId(@Nonnull BridgePlan.Part part) {
        String id = switch (part) {
            case DECK -> deckBlockId;
            case RAIL -> railBlockId;
            case POST -> postBlockId;
        };
        return id == null ? "" : id;
    }

    public boolean alongZ() {
        return alongZ;
    }

    public int length() {
        return length;
    }

    /** What the sign asks for: one line of any wood or any stone. */
    @Nonnull
    public List<MaterialRequirement> materials() {
        if (resourceTypeId == null || resourceTypeId.isBlank() || count <= 0) {
            return List.of();
        }
        return List.of(MaterialRequirement.ofResourceType(resourceTypeId, count));
    }

    @Nullable
    public String resourceTypeId() {
        return resourceTypeId;
    }
}
