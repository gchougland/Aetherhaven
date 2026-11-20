package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.museum.show.MuseumShow;
import com.hexvane.aetherhaven.museum.show.ShowBlock;
import com.hexvane.aetherhaven.museum.show.ShowCreature;
import com.hexvane.aetherhaven.museum.show.ShowFigure;
import com.hexvane.aetherhaven.museum.show.ShowHabitat;
import com.hexvane.aetherhaven.museum.show.ShowItem;
import com.hexvane.aetherhaven.museum.show.ShowPosed;
import com.hexvane.aetherhaven.museum.show.ShowSpecimen;
import com.hexvane.aetherhaven.museum.show.ShowStage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The registry of the eight ways an exhibit is shown (DESIGN 3.1). The list is closed: a pack cannot add a ninth.
 * OWNER: the coordinator; frozen with the B0 seams, change it only through a REQUEST.
 *
 * <p>The order of one reconcile (DESIGN 4.2 step 6), run by the dispatcher {@code MuseumDisplayService} (m2-mounts)
 * on the interior's thread after the sections were woken:
 * <ol>
 *   <li>{@link #habitat()}{@code .water(context)}: habitat water;</li>
 *   <li>{@code stage} then {@code block}: {@link #BLOCK_ORDER};</li>
 *   <li>set pieces up to the town's stage ({@code MuseumFixtures}, m2-setpieces);</li>
 *   <li>entities, in {@link #ENTITY_ORDER}: item, posed, figure, creature, habitat (then
 *       {@link #habitat()}{@code .leash(context)}), specimen;</li>
 *   <li>{@code sweep} of every way, in {@link #WORDS} order.</li>
 * </ol>
 */
public final class MuseumShows {
    public static final String ITEM = "item";
    public static final String POSED = "posed";
    public static final String FIGURE = "figure";
    public static final String CREATURE = "creature";
    public static final String HABITAT = "habitat";
    public static final String BLOCK = "block";
    public static final String STAGE = "stage";
    public static final String SPECIMEN = "specimen";

    /** The eight words, in the order of the design's table. */
    public static final List<String> WORDS = List.of(ITEM, POSED, FIGURE, CREATURE, HABITAT, BLOCK, STAGE, SPECIMEN);
    /** Reconcile part 2: the ways that only write blocks. */
    public static final List<String> BLOCK_ORDER = List.of(STAGE, BLOCK);
    /** Reconcile part 4: the ways that own entities. */
    public static final List<String> ENTITY_ORDER = List.of(ITEM, POSED, FIGURE, CREATURE, HABITAT, SPECIMEN);

    private static final ShowHabitat HABITAT_SHOW = new ShowHabitat();
    private static final Map<String, MuseumShow> SHOWS = new LinkedHashMap<>();

    static {
        SHOWS.put(ITEM, new ShowItem());
        SHOWS.put(POSED, new ShowPosed());
        SHOWS.put(FIGURE, new ShowFigure());
        SHOWS.put(CREATURE, new ShowCreature());
        SHOWS.put(HABITAT, HABITAT_SHOW);
        SHOWS.put(BLOCK, new ShowBlock());
        SHOWS.put(STAGE, new ShowStage());
        SHOWS.put(SPECIMEN, new ShowSpecimen());
    }

    private MuseumShows() {}

    /** Whether this is one of the eight words. */
    public static boolean known(@Nullable String word) {
        return word != null && SHOWS.containsKey(word);
    }

    /** The way a word names, or null when the word is not one of the eight. */
    @Nullable
    public static MuseumShow of(@Nullable String word) {
        return word == null ? null : SHOWS.get(word);
    }

    /** All eight, in {@link #WORDS} order. */
    @Nonnull
    public static List<MuseumShow> all() {
        return List.copyOf(SHOWS.values());
    }

    /** The habitat way with its two extra steps (water before everything, leash points after its reconcile). */
    @Nonnull
    public static ShowHabitat habitat() {
        return HABITAT_SHOW;
    }

    private static volatile java.util.function.Consumer<MuseumShow.Context> setPieceStep = context -> {};

    /**
     * m2-setpieces: called once from {@code MuseumFixtures.register}. The step brings every set piece up to the
     * town's stage (reconcile part 3); it runs on the interior's thread, synchronously, like a show.
     */
    public static void setPieceStep(@Nonnull java.util.function.Consumer<MuseumShow.Context> step) {
        setPieceStep = step;
    }

    /**
     * THE reconcile of DESIGN 4.2 step 6, in the order written on this class. Interior world thread, synchronous,
     * idempotent. The caller has already woken every section inside {@code context.boxes()}
     * ({@code MuseumDisplayService.wake}).
     *
     * <p>Callers: m2-plan ({@code MuseumInteriorService}, after every build and every wake, with {@code placed}
     * null: everything runs, strays are swept), m2-mounts ({@code MuseumDonations}, after a placing) and m2-extras
     * (after a take-back), both with {@code placed} set: stage, block, the set pieces and that seat's own way run,
     * nothing is swept.
     *
     * <p>Who swaps a fixture's {@code states}: {@code ShowStage} (m2-mounts) owns every state block of every kind,
     * whatever the kind's own way is (the cloche of an {@code item} Feast Setting, the flag of a {@code posed} Find
     * Square, the lamp of a {@code block} Seam Frame, the hatch and gate's open state, the Resident Board's cards
     * from its habitat's count). Bay Lamp, Set Plaque, Wing Sign and Tank Lamp are set pieces (m2-setpieces).
     */
    @Nonnull
    public static MuseumShow.Result reconcile(@Nonnull MuseumShow.Context context) {
        MuseumShow.Result total = MuseumShow.Result.NONE;
        MuseumSeat placed = context.placed();
        if (placed != null) {
            if (HABITAT.equals(placed.show())) {
                HABITAT_SHOW.water(context);
            }
            // Fixture states (a lifted cloche, a raised flag, a lit seam lamp, an inked Resident Board) are blocks:
            // stage and block always run, so they change at the moment of placing and not at the next wake.
            for (String word : BLOCK_ORDER) {
                total = total.plus(SHOWS.get(word).reconcile(context));
            }
            setPieceStep.accept(context);
            // m2-game2: the way the seat is REALLY shown (a block seat with a Level 2 entry, or whose item is no block,
            // stands as an item display; a posed seat with a block item stands as its block, done above).
            String way = placed.itemId() == null ? placed.show() : MuseumDisplayService.wayOf(context, placed);
            MuseumShow show = of(way);
            if (show != null && ENTITY_ORDER.contains(way)) {
                total = total.plus(show.reconcile(context));
            }
            return total;
        }
        HABITAT_SHOW.water(context);
        for (String word : BLOCK_ORDER) {
            total = total.plus(SHOWS.get(word).reconcile(context));
        }
        setPieceStep.accept(context);
        for (String word : ENTITY_ORDER) {
            total = total.plus(SHOWS.get(word).reconcile(context));
            if (HABITAT.equals(word)) {
                HABITAT_SHOW.leash(context);
            }
        }
        int swept = 0;
        for (MuseumShow show : SHOWS.values()) {
            swept += show.sweep(context);
        }
        return total.plus(new MuseumShow.Result(0, swept, 0));
    }

    /** What each way shows in the world right now, by word, for the checks. Interior world thread. */
    @Nonnull
    public static Map<String, Integer> count(@Nonnull MuseumShow.Context context) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Map.Entry<String, MuseumShow> entry : SHOWS.entrySet()) {
            counts.put(entry.getKey(), entry.getValue().count(context));
        }
        return counts;
    }
}
