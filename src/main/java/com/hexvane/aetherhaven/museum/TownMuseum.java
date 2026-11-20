package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a town remembers about Museum. Saved inside the town record by Gson: plain fields, a no-argument
 * constructor, string keys in maps, and getters that tolerate fields missing from older saves.
 *
 * <p>Nothing here is ever pruned. An exhibit whose item is missing today (its pack was removed) keeps its record,
 * and is shown again when the item comes back.
 */
public final class TownMuseum {
    /** Wing id to what that wing holds. */
    private Map<String, WingState> wings;

    /** The layout version the town's walk-in interior was last built from. Null on saves from before the interior. */
    private Integer interiorLayout;

    public TownMuseum() {}

    /** The layout version of the interior as it stands, or -1 when it was never built. */
    public int builtInteriorLayout() {
        return interiorLayout == null ? -1 : interiorLayout;
    }

    public void markInteriorBuilt(int layoutVersion) {
        interiorLayout = layoutVersion;
    }

    /**
     * What the interior's last build put down, each box as {minX, minY, minZ, maxX, maxY, maxZ} in the interior
     * world. Null on saves from before bounds were recorded (layout version 1 and the stand-in).
     */
    private List<int[]> interiorBounds;

    /** The boxes the last build covered; empty when they were never recorded. */
    @Nonnull
    public List<int[]> builtInteriorBounds() {
        List<int[]> boxes = new ArrayList<>();
        if (interiorBounds != null) {
            for (int[] box : interiorBounds) {
                if (box != null && box.length == 6) {
                    boxes.add(box.clone());
                }
            }
        }
        return boxes;
    }

    /** Records a build: its layout version and the boxes it covered, so a later layout can clear them first. */
    public void markInteriorBuilt(int layoutVersion, @Nonnull List<int[]> bounds) {
        interiorLayout = layoutVersion;
        interiorBounds = new ArrayList<>();
        for (int[] box : bounds) {
            if (box != null && box.length == 6) {
                interiorBounds.add(box.clone());
            }
        }
    }

    /** Who gave an exhibit and when. The day is a game epoch day, which is negative in year one. */
    public static final class Donation {
        private String donor;
        private String donorUuid;
        private Long day;

        public Donation() {}

        public Donation(@Nullable String donor, @Nullable String donorUuid, @Nullable Long day) {
            this.donor = donor;
            this.donorUuid = donorUuid;
            this.day = day;
        }

        @Nonnull
        public String donor() {
            return donor == null ? "" : donor;
        }

        @Nullable
        public String donorUuid() {
            return donorUuid;
        }

        /** Null when the day was never recorded. */
        @Nullable
        public Long day() {
            return day;
        }
    }

    public static final class WingState {
        /** Item id to its donation. */
        private Map<String, Donation> donated;
        /** The {@code atCount} of every reward step already paid. */
        private List<Integer> paidSteps;
        /** Set when the wing was first filled, so the town log line and the event happen once. */
        private boolean completed;

        public WingState() {}

        @Nonnull
        public Map<String, Donation> donated() {
            if (donated == null) {
                donated = new LinkedHashMap<>();
            }
            return donated;
        }

        @Nonnull
        public List<Integer> paidSteps() {
            if (paidSteps == null) {
                paidSteps = new ArrayList<>();
            }
            return paidSteps;
        }

        public boolean paid(int atCount) {
            return paidSteps != null && paidSteps.contains(atCount);
        }

        public void markPaid(int atCount) {
            if (!paid(atCount)) {
                paidSteps().add(atCount);
            }
        }

        public boolean completed() {
            return completed;
        }

        public void markCompleted() {
            completed = true;
        }
    }

    @Nonnull
    public Map<String, WingState> wings() {
        if (wings == null) {
            wings = new LinkedHashMap<>();
        }
        return wings;
    }

    /** The wing's state, made when missing. */
    @Nonnull
    public WingState wing(@Nonnull String wingId) {
        WingState state = wings().get(wingId);
        if (state == null) {
            state = new WingState();
            wings.put(wingId, state);
        }
        return state;
    }

    /** The wing's state, or null when nothing was ever donated to it. Never creates anything. */
    @Nullable
    public WingState peekWing(@Nonnull String wingId) {
        return wings == null ? null : wings.get(wingId);
    }

    @Nullable
    public Donation donation(@Nonnull String wingId, @Nonnull String itemId) {
        WingState state = peekWing(wingId);
        return state == null || state.donated == null ? null : state.donated.get(itemId);
    }
}
