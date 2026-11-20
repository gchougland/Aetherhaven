package com.hexvane.aetherhaven.museum.show;

import com.hexvane.aetherhaven.museum.MuseumPlanGenerator;
import com.hexvane.aetherhaven.museum.MuseumSeat;
import com.hexvane.aetherhaven.museum.TownMuseum;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One of the eight ways an exhibit is shown (DESIGN 3.1). OWNER: the coordinator; frozen with the B0 seams, change it
 * only through a REQUEST. Each implementation ({@code ShowItem} ... {@code ShowSpecimen}) belongs to the role named in
 * its file.
 *
 * <p>The rules every implementation keeps:
 * <ul>
 *   <li>All three methods run on the INTERIOR world's thread, are synchronous and finish before they return. The
 *       dispatcher ({@code MuseumDisplayService}, m2-mounts) has already woken every section inside
 *       {@link Context#boxes()}; an implementation never loads chunks and never waits.</li>
 *   <li>{@link #reconcile} is idempotent: a second call right after the first returns {@code spawned == 0 &&
 *       removed == 0}. It makes the world match plan + record for the seats whose kind shows this way, and touches
 *       nothing that belongs to another way.</li>
 *   <li>An implementation reads the town record only through {@link Context#record()} and never writes to it.</li>
 *   <li>Everything it puts into the world must be recognisable again after a restart by what it is and where it is
 *       (no remembered entity ids), so {@link #sweep} and {@link #count} work on a museum woken from disk.</li>
 * </ul>
 */
public interface MuseumShow {
    /** The word of DESIGN 3.1 this way answers to: one of {@code MuseumShows.WORDS}. */
    @Nonnull
    String word();

    /**
     * Makes the world show exactly what the record says for this way's seats. World thread, synchronous, idempotent.
     * When {@link Context#placed()} is set, this call follows a placing by a player: the implementation may play the
     * placing effect for that one seat (and only when it is one of its own).
     */
    @Nonnull
    Result reconcile(@Nonnull Context context);

    /**
     * Removes everything of this way's kind inside {@link Context#boxes()} that belongs to no seat of the plan
     * (strays). World thread, synchronous. Returns how many things were removed. Runs after every reconcile of every
     * way (DESIGN 4.2 step 6, part 5).
     */
    int sweep(@Nonnull Context context);

    /** How many exhibits this way is showing in the world right now, read from the world, for the checks. */
    int count(@Nonnull Context context);

    /**
     * What a show needs. {@code plan} holds mounts, seats and habitats in INTERIOR WORLD coordinates, already turned.
     * {@code boxes} are the recorded build boxes, each {minX, minY, minZ, maxX, maxY, maxZ}. {@code placed} is the one
     * seat a player has just filled or emptied (a placing or a take-back), or null on a build or a wake; a show plays
     * its placing effect only when {@code shown(placed)} is true.
     *
     * <p>{@code record} is a SNAPSHOT: the town record lives on the HOME world's thread, shows run on the interior's.
     * The caller makes it with {@code TownMuseum.snapshot()} on the home thread and never hands over the live object.
     */
    record Context(
        @Nonnull UUID townId,
        @Nonnull World interior,
        @Nonnull MuseumPlanGenerator.Plan plan,
        @Nonnull TownMuseum record,
        @Nonnull List<int[]> boxes,
        @Nullable MuseumSeat placed
    ) {
        /** Whether the record says this seat's exhibit was given. A spare seat with no exhibit is never shown. */
        public boolean shown(@Nonnull MuseumSeat seat) {
            return seat.itemId() != null && record.donation(seat.wingId(), seat.itemId()) != null;
        }
    }

    /** What a reconcile did. {@code kept} counts exhibits that were already right. */
    record Result(int spawned, int removed, int kept) {
        public static final Result NONE = new Result(0, 0, 0);

        @Nonnull
        public Result plus(@Nonnull Result other) {
            return new Result(spawned + other.spawned, removed + other.removed, kept + other.kept);
        }

        public boolean nothingToDo() {
            return spawned == 0 && removed == 0;
        }
    }
}
