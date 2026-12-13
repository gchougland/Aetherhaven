package com.hexvane.aetherhaven.museum;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Something in a room that changes with the collection: the shape of
 * {@code Server/Aetherhaven/Museum/SetPieces/<any>.json} (DESIGN 4.1) after it was read. It generalises the fossil
 * and the banners. OWNER: the coordinator; frozen with the B0 seams, change it only through a REQUEST. The reader and
 * the engine are {@code MuseumFixtures} (m2-setpieces).
 *
 * <p>Cells and points are in the ROOM's own coordinates, as in the file; the engine turns them with
 * {@code MuseumPlanGenerator.Plan.toWorld}. A set piece has exactly one effect: {@code blocks} at {@code cell} (one
 * block per stage), or {@code writes} (a list of block writes per stage), or a {@code specimen}.
 *
 * @param schema   file schema, 1
 * @param id       unique id; a sticky piece's highest stage is saved under it in {@code TownMuseum.stages}
 * @param room     the room's id, or {@code rotunda}, {@code hall}, {@code end} for the spine
 * @param wing     the wing its conditions count, when not the room's own
 * @param sticky   a stage once reached never goes down
 * @param when     what its stage is counted from
 * @param cell     where {@code blocks} are set, or null
 * @param facing   the facing of {@code blocks}, as built in a west room
 * @param blocks   one block id per stage, stage 1 first (stage 0 is "nothing changed")
 * @param writes   one list of block writes per stage, applied in order up to the stage
 * @param specimen a still model that appears at stage 1, or null
 */
public record MuseumSetPiece(
    int schema,
    @Nonnull String id,
    @Nonnull String room,
    @Nullable String wing,
    boolean sticky,
    @Nonnull When when,
    @Nullable int[] cell,
    @Nullable String facing,
    @Nonnull List<String> blocks,
    @Nonnull List<List<Write>> writes,
    @Nullable Specimen specimen
) {
    /**
     * The conditions, counted over the town record only. Exactly one is set. A list of numbers is one threshold per
     * stage, rising. {@code wingComplete}, {@code setComplete}, {@code mountComplete} and {@code allOf} have one
     * stage.
     *
     * @param museumFraction thresholds of the Count as a fraction of the catalogue
     * @param wingFraction   thresholds of the piece's wing as a fraction
     * @param wingComplete   a wing id: stage 1 while that wing's sticky completed flag is set
     * @param setComplete    a set id in the piece's wing: stage 1 when every exhibit of the set is on show
     * @param mountComplete  a mount id in the piece's room: stage 1 when every bound seat of the mount is filled
     * @param habitatCount   habitat id in the piece's room to thresholds of its resident count
     * @param allOf          item ids of the piece's wing: stage 1 when all are on show
     * @param bossDefeated   a boss memory id (e.g. {@code Goblin_Gobliterator}): stage 1 once a member of the town has
     *                       helped defeat it
     */
    /** Joins the memory ids of a {@code bossDefeated} list in {@link When#bossDefeated()}. */
    public static final String BOSS_SEPARATOR = "|";

    /** The memory ids a {@code bossDefeated} condition names (any one defeated counts). */
    @Nonnull
    public static List<String> bossIds(@Nullable String bossDefeated) {
        return bossDefeated == null || bossDefeated.isEmpty() ? List.of() : List.of(bossDefeated.split("\\|"));
    }

    public record When(
        @Nullable double[] museumFraction,
        @Nullable double[] wingFraction,
        @Nullable String wingComplete,
        @Nullable String setComplete,
        @Nullable String mountComplete,
        @Nonnull Map<String, int[]> habitatCount,
        @Nonnull List<String> allOf,
        @Nullable String bossDefeated
    ) {
        public static final When NEVER = new When(null, null, null, null, null, null, null, null);

        public When(@Nullable double[] museumFraction, @Nullable double[] wingFraction, @Nullable String wingComplete,
                    @Nullable String setComplete, @Nullable String mountComplete, @Nullable Map<String, int[]> habitatCount,
                    @Nullable List<String> allOf) {
            this(museumFraction, wingFraction, wingComplete, setComplete, mountComplete, habitatCount, allOf, null);
        }

        public When {
            habitatCount = habitatCount == null ? Map.of() : new LinkedHashMap<>(habitatCount);
            allOf = allOf == null ? List.of() : List.copyOf(allOf);
        }
    }

    /** One block set by a stage: a cell in the room's coordinates and a block id. In the file: {@code [x, y, z, "Block"]}. */
    /**
     * One cell a stage writes. {@code block} is a block id, or {@code fluid:<FluidId>} (m2-glue2: the water of a
     * basin or a cascade, written into the fluid section like a habitat's). {@code facing} is the way the block's
     * front looks in the ROOM's own coordinates (south when left out); the engine turns it with the room.
     */
    public record Write(int x, int y, int z, @Nonnull String block, @Nullable String facing) {
        public static final String FLUID = "fluid:";

        public Write(int x, int y, int z, @Nonnull String block) {
            this(x, y, z, block, null);
        }

        /** The fluid id when this write is a fluid, else null. */
        @Nullable
        public String fluid() {
            return block.startsWith(FLUID) ? block.substring(FLUID.length()) : null;
        }
    }

    /**
     * A still model: a ModelAsset id, a point in the room's coordinates, yaw in degrees as built in a west room, scale (0: 1).
     * {@code posed}: the model stands in its asset's {@code Idle} (a statue's held pose) instead of its bind pose.
     */
    public record Specimen(@Nonnull String model, double x, double y, double z, float yawDegrees, double scale, boolean posed) {
        public Specimen(@Nonnull String model, double x, double y, double z, float yawDegrees, double scale) {
            this(model, x, y, z, yawDegrees, scale, false);
        }
    }

    public MuseumSetPiece {
        schema = schema <= 0 ? 1 : schema;
        id = id == null ? "" : id.trim();
        room = room == null ? "" : room.trim();
        wing = wing == null || wing.isBlank() ? null : wing.trim();
        when = when == null ? When.NEVER : when;
        cell = cell == null || cell.length != 3 ? null : cell.clone();
        blocks = blocks == null ? List.of() : List.copyOf(blocks);
        List<List<Write>> stages = new ArrayList<>();
        if (writes != null) {
            for (List<Write> stage : writes) {
                stages.add(stage == null ? List.of() : List.copyOf(stage));
            }
        }
        writes = List.copyOf(stages);
    }

    public boolean valid() {
        return !id.isEmpty() && !room.isEmpty() && stages() > 0;
    }

    /** How many stages the piece has above "nothing changed". */
    public int stages() {
        if (specimen != null) {
            return 1;
        }
        return Math.max(cell == null ? 0 : blocks.size(), writes.size());
    }
}
