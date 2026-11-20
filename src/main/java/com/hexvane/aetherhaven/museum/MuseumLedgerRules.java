package com.hexvane.aetherhaven.museum;

import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Plain rules behind the Curator's ledger, kept apart from the page so they can be tested without a server. */
public final class MuseumLedgerRules {
    /** Page id the Ledger block's {@code OpenCustomUI} interaction names. */
    public static final String PAGE_ID = "AetherhavenMuseumLedger";
    /** A town's galleries live in a world of this name followed by the town id. */
    public static final String INTERIOR_WORLD_PREFIX = "instance-aetherhaven_museum-";

    /** Where one reward step of a wing stands. */
    public enum StepState {
        /** Already given. */
        PAID,
        /** Reached but not given yet, because the pack was full: the player may collect it. */
        READY,
        /** The first step still to earn. */
        NEXT,
        /** Further off. */
        LATER
    }

    private MuseumLedgerRules() {}

    /** The town whose galleries this world is, or null when the world is not a museum interior. */
    @Nullable
    public static UUID townIdFromWorldName(@Nullable String worldName) {
        if (worldName == null || !worldName.startsWith(INTERIOR_WORLD_PREFIX)) {
            return null;
        }
        try {
            return UUID.fromString(worldName.substring(INTERIOR_WORLD_PREFIX.length()));
        } catch (IllegalArgumentException notATown) {
            return null;
        }
    }

    /**
     * The state of every step, in order. {@code needed} is how many exhibits each step asks for, {@code paid} whether
     * each was given. Only the first unpaid step not yet reached is NEXT.
     */
    @Nonnull
    public static List<StepState> stepStates(@Nonnull List<Integer> needed, @Nonnull List<Boolean> paid, int donated) {
        StepState[] out = new StepState[needed.size()];
        boolean nextShown = false;
        for (int index = 0; index < out.length; index++) {
            if (paid.get(index)) {
                out[index] = StepState.PAID;
            } else if (donated >= needed.get(index)) {
                out[index] = StepState.READY;
            } else if (!nextShown) {
                out[index] = StepState.NEXT;
                nextShown = true;
            } else {
                out[index] = StepState.LATER;
            }
        }
        return List.of(out);
    }
}
