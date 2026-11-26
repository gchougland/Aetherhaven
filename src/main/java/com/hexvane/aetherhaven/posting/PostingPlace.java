package com.hexvane.aetherhaven.posting;

import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Where a posted NPC is supposed to be. Immutable. Saved as one string ({@link #encode()}), so a place kind added
 * later cannot break an older save: an unknown string reads back as {@code null} and the posting is left alone.
 *
 * <p>{@link Kind#TOWN} always means the posting's own town. {@link Kind#POINT} is a debug place with raw
 * coordinates, used by {@code /ah posting set} and by tests.
 */
public final class PostingPlace {
    public enum Kind {
        TOWN,
        OUTPOST,
        LANDMARK,
        AWAY,
        POINT
    }

    public static final PostingPlace TOWN = new PostingPlace(Kind.TOWN, "", 0.0, 0.0, 0.0);

    @Nonnull
    private final Kind kind;
    @Nonnull
    private final String id;
    private final double x;
    private final double y;
    private final double z;

    private PostingPlace(@Nonnull Kind kind, @Nonnull String id, double x, double y, double z) {
        this.kind = kind;
        this.id = id;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    @Nonnull
    public static PostingPlace outpost(@Nonnull String outpostId) {
        return new PostingPlace(Kind.OUTPOST, outpostId.trim(), 0.0, 0.0, 0.0);
    }

    @Nonnull
    public static PostingPlace landmark(@Nonnull String landmarkId) {
        return new PostingPlace(Kind.LANDMARK, landmarkId.trim(), 0.0, 0.0, 0.0);
    }

    /** Somewhere off the map (an expedition, say). An NPC that is away has no entity anywhere. */
    @Nonnull
    public static PostingPlace away(@Nonnull String reason) {
        return new PostingPlace(Kind.AWAY, reason.trim(), 0.0, 0.0, 0.0);
    }

    /** Debug place: raw world coordinates. */
    @Nonnull
    public static PostingPlace point(double x, double y, double z) {
        return new PostingPlace(Kind.POINT, "", x, y, z);
    }

    @Nonnull
    public Kind kind() {
        return kind;
    }

    /** Outpost id, landmark id or away reason; empty for {@code TOWN} and {@code POINT}. */
    @Nonnull
    public String id() {
        return id;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public boolean isTown() {
        return kind == Kind.TOWN;
    }

    /** True when an NPC posted here has no entity in the world at all. */
    public boolean hasNoEntity() {
        return kind == Kind.AWAY;
    }

    @Nonnull
    public String encode() {
        return switch (kind) {
            case TOWN -> "TOWN";
            case POINT -> "POINT:" + trim(x) + "," + trim(y) + "," + trim(z);
            default -> kind.name() + ":" + id;
        };
    }

    @Nonnull
    private static String trim(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1.0e15 ? Long.toString((long) v) : Double.toString(v);
    }

    /**
     * Reads {@link #encode()} back. Also accepts lower case and {@code =} for {@code :}, so it can be typed in a
     * command. Returns null for anything it does not understand.
     */
    @Nullable
    public static PostingPlace parse(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        int sep = s.indexOf(':');
        if (sep < 0) {
            sep = s.indexOf('=');
        }
        String head = (sep < 0 ? s : s.substring(0, sep)).trim().toUpperCase(Locale.ROOT);
        String tail = sep < 0 ? "" : s.substring(sep + 1).trim();
        switch (head) {
            case "TOWN":
                return tail.isEmpty() ? TOWN : null;
            case "OUTPOST":
                return tail.isEmpty() ? null : outpost(tail);
            case "LANDMARK":
                return tail.isEmpty() ? null : landmark(tail);
            case "AWAY":
                return away(tail);
            case "POINT": {
                String[] parts = tail.split("[,;/ ]+");
                if (parts.length != 3) {
                    return null;
                }
                try {
                    double px = Double.parseDouble(parts[0]);
                    double py = Double.parseDouble(parts[1]);
                    double pz = Double.parseDouble(parts[2]);
                    if (!Double.isFinite(px) || !Double.isFinite(py) || !Double.isFinite(pz)) {
                        return null;
                    }
                    return point(px, py, pz);
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            default:
                return null;
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PostingPlace other && encode().equals(other.encode());
    }

    @Override
    public int hashCode() {
        return encode().hashCode();
    }

    @Override
    public String toString() {
        return encode();
    }
}
