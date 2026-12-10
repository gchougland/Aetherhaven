package com.hexvane.aetherhaven.bridge;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;

/**
 * Every block of one bridge, worked out from its two ends with no game code involved.
 *
 * <p>The ends are solid blocks on the two banks and are never touched. The deck fills the gap between them, flush with
 * them, the chosen number of blocks wide. A railing stands on both outer rows of the deck. Every sixth deck block a pair of posts
 * goes down from under the outer rows to the ground or the water bed, at most {@link #MAX_POST_DEPTH} blocks. A span
 * of {@link #ARCH_MIN_LENGTH} or more rises in one smooth arch, about a block for every ten blocks of length.
 */
public final class BridgePlan {
    public static final int DECK_WIDTH = 3;
    public static final int MAX_WIDTH = 9;
    public static final int POST_SPACING = 6;
    public static final int MAX_POST_DEPTH = 20;
    public static final int ARCH_MIN_LENGTH = 12;

    public enum Part {
        POST,
        DECK,
        RAIL
    }

    public record Cell(int x, int y, int z, @Nonnull Part part) {}

    /** The world as the plan needs it: whether a cell is free for a bridge block. */
    public interface Terrain {
        boolean open(int x, int y, int z);
    }

    private final List<Cell> cells;
    private final int length;
    private final boolean alongZ;
    private final Map<Part, Integer> counts;

    private BridgePlan(@Nonnull List<Cell> cells, int length, boolean alongZ) {
        this.alongZ = alongZ;
        this.cells = List.copyOf(cells);
        this.length = length;
        Map<Part, Integer> byPart = new EnumMap<>(Part.class);
        for (Part part : Part.values()) {
            byPart.put(part, 0);
        }
        for (Cell cell : cells) {
            byPart.merge(cell.part(), 1, Integer::sum);
        }
        this.counts = byPart;
    }

    /** Posts first, then the deck, then the railing, so nothing is placed before what holds it up. */
    @Nonnull
    public List<Cell> cells() {
        return cells;
    }

    /** Deck blocks from bank to bank. */
    public int length() {
        return length;
    }

    boolean alongZ() {
        return alongZ;
    }

    public int count(@Nonnull Part part) {
        return counts.get(part);
    }

    /** One item per block, by item id, in the order deck, railing, posts. Parts that share a block are added up. */
    @Nonnull
    public Map<String, Integer> materials(@Nonnull BridgeStyle style) {
        Map<String, Integer> cost = new LinkedHashMap<>();
        add(cost, style.deckBlockId(), count(Part.DECK));
        add(cost, style.railBlockId(), count(Part.RAIL));
        add(cost, style.postBlockId(), count(Part.POST));
        return cost;
    }

    private static void add(@Nonnull Map<String, Integer> cost, @Nonnull String itemId, int count) {
        if (count > 0) {
            cost.merge(itemId, count, Integer::sum);
        }
    }

    /** The highest the arch lifts a bridge's middle above the straight line between its banks. */
    public static final int MAX_ARCH_RISE = 8;

    /** How far the middle of a span of this length rises: nothing under {@link #ARCH_MIN_LENGTH}, then a block per ten. */
    public static int archRise(int length) {
        if (length < ARCH_MIN_LENGTH) {
            return 0;
        }
        return Math.min(MAX_ARCH_RISE, Math.max(1, (int) Math.round(length / 10.0)));
    }

    /** Whether the deck block at this index (0 is beside the first end) stands above the straight line between the banks. */
    public static boolean arched(int index, int length) {
        return deckY(index, length, 0, 0) > 0;
    }

    /**
     * Height of the deck block at this index: the straight line between the banks with one smooth arch over it. The
     * curve bends one way only, so the deck rises to its top and falls from it without ever dipping in between, and
     * it is gentle enough that no step is more than one block.
     */
    public static int deckY(int index, int length, int startY, int endY) {
        double t = (index + 1) / (double) (length + 1);
        double line = (endY - startY) * t;
        double arch = 4.0 * archRise(length) * t * (1.0 - t);
        return startY + (int) Math.round(line + arch);
    }

    /** Whether this deck index stands on posts. The block beside a bank never does: the bank holds it. */
    public static boolean posted(int index, int length) {
        return index % POST_SPACING == POST_SPACING - 1 && index < length - 1;
    }

    /**
     * @throws IllegalArgumentException when {@link BridgeSpanRules#check} does not allow the two ends
     */
    @Nonnull
    public static BridgePlan plan(int ax, int ay, int az, int bx, int by, int bz, @Nonnull Terrain terrain) {
        return plan(ax, ay, az, bx, by, bz, DECK_WIDTH, terrain);
    }

    @Nonnull
    public static BridgePlan plan(int ax, int ay, int az, int bx, int by, int bz, int width, @Nonnull Terrain terrain) {
        if (width < DECK_WIDTH || width > MAX_WIDTH) {
            throw new IllegalArgumentException("Unsupported bridge width: " + width);
        }
        BridgeSpanRules.Verdict verdict = BridgeSpanRules.check(ax, ay, az, bx, by, bz);
        if (verdict != BridgeSpanRules.Verdict.OK) {
            throw new IllegalArgumentException("Not a bridge span: " + verdict);
        }
        int length = BridgeSpanRules.length(ax, az, bx, bz);
        int stepX = Integer.signum(bx - ax);
        int stepZ = Integer.signum(bz - az);
        // The deck widens across the line of travel.
        int sideX = stepX == 0 ? 1 : 0;
        int sideZ = stepZ == 0 ? 1 : 0;
        int firstSide = -(width / 2);
        int lastSide = firstSide + width - 1;
        List<Cell> posts = new ArrayList<>();
        List<Cell> deck = new ArrayList<>();
        List<Cell> rails = new ArrayList<>();
        for (int i = 0; i < length; i++) {
            int cx = ax + stepX * (i + 1);
            int cz = az + stepZ * (i + 1);
            int y = deckY(i, length, ay, by);
            for (int side = firstSide; side <= lastSide; side++) {
                int x = cx + sideX * side;
                int z = cz + sideZ * side;
                deck.add(new Cell(x, y, z, Part.DECK));
                if (side != firstSide && side != lastSide) {
                    continue;
                }
                rails.add(new Cell(x, y + 1, z, Part.RAIL));
                if (posted(i, length)) {
                    for (int depth = 1; depth <= MAX_POST_DEPTH && terrain.open(x, y - depth, z); depth++) {
                        posts.add(new Cell(x, y - depth, z, Part.POST));
                    }
                }
            }
        }
        // Lowest post block first, so each stands on the one before it.
        posts.sort((a, b) -> Integer.compare(a.y(), b.y()));
        List<Cell> all = new ArrayList<>(posts.size() + deck.size() + rails.size());
        all.addAll(posts);
        all.addAll(deck);
        all.addAll(rails);
        return new BridgePlan(all, length, stepZ != 0);
    }
}
