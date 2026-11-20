package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumDisplayService;
import com.hexvane.aetherhaven.museum.MuseumFixtureKind;
import com.hexvane.aetherhaven.museum.MuseumFixtureKinds;
import com.hexvane.aetherhaven.museum.MuseumFixtures;
import com.hexvane.aetherhaven.museum.MuseumHabitat;
import com.hexvane.aetherhaven.museum.MuseumMount;
import com.hexvane.aetherhaven.museum.MuseumSeat;
import com.hexvane.aetherhaven.museum.MuseumShows;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The {@code stage} way of DESIGN 3.1: a fixture's own block swapped for another of its states. OWNER: m2-mounts.
 *
 * <p>This way owns every {@code states} and {@code statesByItem} block of every kind, whatever the kind's own way of
 * showing is, and runs on every placing:
 * <ul>
 *   <li>{@code statesByItem}: the state of the item that was given (the Hide Frame's hide);</li>
 *   <li>{@code "1"} .. {@code "n"}: the count of seats that are filled (the Series Shelf's spines), the highest
 *       state that exists at or under the count;</li>
 *   <li>{@code "full"}: every bound seat of the mount is filled (the lifted cloche, the raised flag, the lit seam
 *       lamp, the lit picture lamp);</li>
 *   <li>a habitat's Resident Board: blank, then a quarter, half, three quarters and all of its residents inked;</li>
 *   <li>a habitat's hatch or gate: its {@code open} state for two seconds after a placing there, else shut.</li>
 * </ul>
 * A state block keeps its base's hitbox, so a swap rewrites the same footprint, with the rotation that stands there.
 * A state whose block is not in this game is skipped. Nothing is remembered: the block is the state.
 */
public final class ShowStage implements MuseumShow {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** How long a hatch or a gate stands open after a placing. */
    public static final long OPEN_MS = 2000L;
    private static final int KEPT = 0;
    private static final int WRITTEN = 1;
    private static final int SKIPPED = -1;

    @Nonnull
    @Override
    public String word() {
        return MuseumShows.STAGE;
    }

    @Nonnull
    private static String base(MuseumFixtureKind kind) {
        String empty = kind.states().get("empty");
        return empty != null ? empty : kind.block();
    }

    /** The block a mount's anchor must hold for what the record shows on its seats. */
    @Nonnull
    public static String wanted(@Nonnull Context context, @Nonnull MuseumMount mount, @Nonnull MuseumFixtureKind kind) {
        int bound = 0;
        int shown = 0;
        String byItem = null;
        for (MuseumSeat seat : mount.seats()) {
            if (seat.itemId() == null) {
                continue;
            }
            bound++;
            if (!context.shown(seat)) {
                continue;
            }
            shown++;
            if (byItem == null && !kind.statesByItem().isEmpty()) {
                String given = MuseumDisplayService.shownItemId(context, seat);
                byItem = given == null ? null : kind.statesByItem().get(given);
                if (byItem == null) {
                    byItem = kind.statesByItem().get(seat.itemId());
                }
            }
        }
        if (byItem != null) {
            return byItem;
        }
        for (int count = shown; count >= 1; count--) {
            String step = kind.states().get(Integer.toString(count));
            if (step != null) {
                return step;
            }
        }
        if (bound > 0 && shown == bound && kind.states().get("full") != null) {
            return kind.states().get("full");
        }
        return base(kind);
    }

    /**
     * How far up its states a block stands: the empty state 0, a count state its number, {@code full} and an item's
     * own state above every count. A block that is none of them ranks 0.
     */
    static int rank(@Nonnull MuseumFixtureKind kind, @Nonnull String block) {
        if (block.equals(base(kind))) {
            return 0;
        }
        if (kind.statesByItem().containsValue(block)) {
            return 100000;
        }
        for (java.util.Map.Entry<String, String> state : kind.states().entrySet()) {
            if (!state.getValue().equals(block)) {
                continue;
            }
            if ("full".equals(state.getKey())) {
                return 50000;
            }
            try {
                return Integer.parseInt(state.getKey());
            } catch (NumberFormatException other) {
                return 0; // "empty", "open" and the like
            }
        }
        return 0;
    }

    /** The state of a Resident Board for {@code shown} of {@code total} residents: 0 blank, 4 all inked. */
    public static int boardStep(int shown, int total) {
        if (total <= 0 || shown <= 0) {
            return 0;
        }
        return Math.max(1, Math.min(4, (int) Math.floor(4.0 * shown / total)));
    }

    @Nullable
    private static String blockAt(World world, int x, int y, int z) {
        // m2-glue2: a section that is not in memory reads as Empty through blockType; it is "not loaded" (null), so
        // the state waits for the next reconcile instead of being reported as a mount that lost its block.
        if (ChunkSectionBlockUtil.blockSectionAt(world, x, y, z) == null) {
            return null;
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        return type == null ? null : type.getId();
    }

    /** Makes the anchor at x, y, z hold {@code want}, one of {@code family}. */
    private static int swap(World world, int x, int y, int z, String want, List<String> family, String what) {
        String now = blockAt(world, x, y, z);
        if (now == null) {
            return SKIPPED;
        }
        if (want.equals(now)) {
            return KEPT;
        }
        if (!family.contains(now)) {
            LOG.atWarning().log("Museum: %s at %s %s %s holds %s, not one of its own blocks; its state %s is not written", what, x, y, z, now, want);
            return SKIPPED;
        }
        if (BlockType.getAssetMap().getIndex(want) < 0) {
            LOG.atFine().log("Museum: state block %s of %s is not in this game", want, what);
            return SKIPPED;
        }
        int turn = Math.max(0, ChunkSectionBlockUtil.rotationIndex(world, x, y, z));
        return MuseumFixtures.place(world, want, turn, x, y, z, family) > 0 ? WRITTEN : SKIPPED;
    }

    @Nonnull
    @Override
    public Result reconcile(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return Result.NONE;
        }
        World world = context.interior();
        int raised = 0;
        int lowered = 0;
        int kept = 0;
        MuseumSeat placed = context.placed();
        // m2-fix-sleep (hunt2_worlds 8): a placing or a take-back works from a snapshot of the record that may be older
        // than another placing's, so it touches only its own seat's mount and habitat; on a placing (not a take-back)
        // a mount's state only goes up, so two placings on one Series Shelf a moment apart never step it back. Every
        // other state is put right by the next full reconcile.
        boolean placing = placed != null && context.shown(placed);
        for (MuseumMount mount : context.plan().mounts()) {
            if (placed != null && !(mount.roomId().equals(placed.roomId()) && mount.id().equals(placed.mountId()))) {
                continue;
            }
            MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
            if (kind == null || (kind.states().isEmpty() && kind.statesByItem().isEmpty())) {
                continue;
            }
            String want = wanted(context, mount, kind);
            if (placing) {
                String now = blockAt(world, mount.x(), mount.y(), mount.z());
                if (now != null && rank(kind, now) > rank(kind, want)) {
                    continue;
                }
            }
            int done = swap(world, mount.x(), mount.y(), mount.z(), want, kind.blocks(), "mount " + mount.key());
            if (done == WRITTEN) {
                if (want.equals(base(kind))) {
                    lowered++;
                } else {
                    raised++;
                }
            } else if (done == KEPT && !want.equals(base(kind))) {
                kept++;
            }
        }
        for (MuseumHabitat habitat : context.plan().habitats()) {
            if (placed != null && !(habitat.id().equals(placed.habitatId()) && habitat.roomId().equals(placed.roomId()))) {
                continue;
            }
            MuseumHabitat.Board board = habitat.board();
            MuseumFixtureKind boardKind = board == null ? null : MuseumFixtureKinds.of("resident_board");
            if (boardKind != null) {
                int shown = 0;
                for (MuseumSeat resident : habitat.residents()) {
                    if (context.shown(resident)) {
                        shown++;
                    }
                }
                int step = boardStep(shown, habitat.residents().size());
                String want = step == 0 ? null : boardKind.states().get(Integer.toString(step));
                want = want == null ? base(boardKind) : want;
                int done = swap(world, board.x(), board.y(), board.z(), want, boardKind.blocks(), "board of " + habitat.key());
                if (done == WRITTEN) {
                    raised++;
                } else if (done == KEPT && step > 0) {
                    kept++;
                }
            }
            MuseumHabitat.Use use = habitat.use();
            MuseumFixtureKind useKind = use == null ? null : MuseumFixtureKinds.of(use.kind());
            String open = useKind == null ? null : useKind.states().get("open");
            if (open == null) {
                continue;
            }
            String shut = base(useKind);
            List<String> family = useKind.blocks();
            boolean opens = placed != null && habitat.id().equals(placed.habitatId()) && habitat.roomId().equals(placed.roomId()) && context.shown(placed);
            if (!opens) {
                if (placed == null) {
                    swap(world, use.x(), use.y(), use.z(), shut, family, "hatch of " + habitat.key());
                }
                continue;
            }
            if (swap(world, use.x(), use.y(), use.z(), open, family, "hatch of " + habitat.key()) == WRITTEN) {
                raised++;
            }
            int x = use.x();
            int y = use.y();
            int z = use.z();
            // Shut again after two seconds, on the interior's own thread; a world that has gone to sleep is left alone
            // (the next wake's reconcile shuts it).
            CompletableFuture.delayedExecutor(OPEN_MS, TimeUnit.MILLISECONDS).execute(() -> {
                try {
                    world.execute(() -> swap(world, x, y, z, shut, family, "hatch"));
                } catch (RuntimeException asleep) {
                    LOG.atFine().log("Museum: %s takes no work; its hatch is shut at the next wake", world.getName());
                }
            });
        }
        return new Result(raised, lowered, kept);
    }

    /** A state that should not stand is written back by {@link #reconcile}; there is nothing else to sweep. */
    @Override
    public int sweep(@Nonnull Context context) {
        return 0;
    }

    /** How many mounts and boards stand in a state other than their empty one. */
    @Override
    public int count(@Nonnull Context context) {
        if (context.plan().isEmpty()) {
            return 0;
        }
        int count = 0;
        World world = context.interior();
        for (MuseumMount mount : context.plan().mounts()) {
            MuseumFixtureKind kind = MuseumFixtureKinds.of(mount.kind());
            if (kind == null || (kind.states().isEmpty() && kind.statesByItem().isEmpty())) {
                continue;
            }
            String now = blockAt(world, mount.x(), mount.y(), mount.z());
            if (now != null && !now.equals(base(kind)) && kind.blocks().contains(now)) {
                count++;
            }
        }
        for (MuseumHabitat habitat : context.plan().habitats()) {
            MuseumHabitat.Board board = habitat.board();
            MuseumFixtureKind kind = board == null ? null : MuseumFixtureKinds.of("resident_board");
            if (kind == null) {
                continue;
            }
            String now = blockAt(world, board.x(), board.y(), board.z());
            if (now != null && !now.equals(base(kind)) && kind.blocks().contains(now)) {
                count++;
            }
        }
        return count;
    }
}
