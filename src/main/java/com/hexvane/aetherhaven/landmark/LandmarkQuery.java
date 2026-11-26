package com.hexvane.aetherhaven.landmark;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import javax.annotation.Nonnull;
import org.joml.Vector3dc;

/**
 * A filter over one world's landmarks, from {@link Landmarks#in}. Every filter narrows; nothing set means every
 * landmark the world knows of a known type, outside towns.
 *
 * <p><b>"None known yet" is a normal answer.</b> A landmark exists to the code only after it has been registered,
 * which happens once a player has been near it. Every caller must handle an empty list and an empty
 * {@link Optional}.
 *
 * <p>Distances are horizontal (x and z), measured to the landmark's origin.
 */
public final class LandmarkQuery {
    private final Collection<LandmarkRecord> records;
    private final Function<String, LandmarkType> types;
    private final Function<UUID, Set<UUID>> knownLookup;

    private final Set<String> typeIds = new LinkedHashSet<>();
    private final Set<String> tags = new LinkedHashSet<>();
    private EnumSet<LandmarkState> states;
    private boolean within;
    private double withinX;
    private double withinZ;
    private double withinRadiusSq;
    private Set<UUID> knownIds;
    private boolean notKnown;
    private UUID knownPlayer;
    private UUID claimedBy;
    private boolean unclaimed;
    private boolean excludeInsideTowns = true;

    LandmarkQuery(
        @Nonnull Collection<LandmarkRecord> records,
        @Nonnull Function<String, LandmarkType> types,
        @Nonnull Function<UUID, Set<UUID>> knownLookup
    ) {
        this.records = records;
        this.types = types;
        this.knownLookup = knownLookup;
    }

    /** A query that matches nothing (feature off, or no world). */
    @Nonnull
    static LandmarkQuery empty() {
        return new LandmarkQuery(List.of(), id -> null, uuid -> Set.of());
    }

    /** Only these type ids (any of them). */
    @Nonnull
    public LandmarkQuery type(@Nonnull String... typeIds) {
        for (String id : typeIds) {
            this.typeIds.add(id.trim().toLowerCase(Locale.ROOT));
        }
        return this;
    }

    /** Only types carrying this tag; called again, a landmark must carry every tag named. */
    @Nonnull
    public LandmarkQuery tag(@Nonnull String tag) {
        tags.add(tag.trim().toLowerCase(Locale.ROOT));
        return this;
    }

    /** Only these states (any of them). */
    @Nonnull
    public LandmarkQuery state(@Nonnull LandmarkState first, @Nonnull LandmarkState... more) {
        states = EnumSet.of(first, more);
        return this;
    }

    /** Only landmarks whose origin is within {@code radius} blocks of {@code (x, z)}. */
    @Nonnull
    public LandmarkQuery within(double x, double z, double radius) {
        within = true;
        withinX = x;
        withinZ = z;
        withinRadiusSq = radius * radius;
        return this;
    }

    @Nonnull
    public LandmarkQuery within(@Nonnull Vector3dc centre, double radius) {
        return within(centre.x(), centre.z(), radius);
    }

    /**
     * Only landmarks this player has entered. Answered from the player's saved discoveries while they are online in
     * this world; for a player who is offline or elsewhere this matches nothing.
     */
    @Nonnull
    public LandmarkQuery knownTo(@Nonnull UUID playerUuid) {
        knownPlayer = playerUuid;
        knownIds = null;
        notKnown = false;
        return this;
    }

    /** Only landmarks this player has not entered (same rules as {@link #knownTo}: offline knows nothing). */
    @Nonnull
    public LandmarkQuery unknownTo(@Nonnull UUID playerUuid) {
        knownPlayer = playerUuid;
        knownIds = null;
        notKnown = true;
        return this;
    }

    @Nonnull
    public LandmarkQuery claimedBy(@Nonnull UUID townId) {
        claimedBy = townId;
        unclaimed = false;
        return this;
    }

    @Nonnull
    public LandmarkQuery unclaimed() {
        unclaimed = true;
        claimedBy = null;
        return this;
    }

    /** On by default: landmarks inside a town's land are left out. */
    @Nonnull
    public LandmarkQuery excludeInsideTowns() {
        excludeInsideTowns = true;
        return this;
    }

    /** For admin views: also landmarks inside a town's land. */
    @Nonnull
    public LandmarkQuery includeInsideTowns() {
        excludeInsideTowns = false;
        return this;
    }

    /** Every match, in registration order. */
    @Nonnull
    public List<LandmarkRecord> list() {
        List<LandmarkRecord> out = new ArrayList<>();
        for (LandmarkRecord r : records) {
            if (matches(r)) {
                out.add(r);
            }
        }
        return out;
    }

    public int count() {
        return list().size();
    }

    @Nonnull
    public Optional<LandmarkRecord> first() {
        for (LandmarkRecord r : records) {
            if (matches(r)) {
                return Optional.of(r);
            }
        }
        return Optional.empty();
    }

    /** The match whose origin is nearest to {@code (x, z)}; ties go to the earlier registered. */
    @Nonnull
    public Optional<LandmarkRecord> nearest(double x, double z) {
        return list().stream().min(Comparator.comparingDouble(r -> distanceSq(r, x, z)));
    }

    @Nonnull
    public Optional<LandmarkRecord> nearest(@Nonnull Vector3dc from) {
        return nearest(from.x(), from.z());
    }

    static double distanceSq(@Nonnull LandmarkRecord r, double x, double z) {
        double dx = r.originX() + 0.5 - x;
        double dz = r.originZ() + 0.5 - z;
        return dx * dx + dz * dz;
    }

    private boolean matches(@Nonnull LandmarkRecord r) {
        if (excludeInsideTowns && r.insideTown()) {
            return false;
        }
        LandmarkType type = types.apply(r.type());
        if (type == null) {
            return false;
        }
        if (!typeIds.isEmpty() && !typeIds.contains(r.type())) {
            return false;
        }
        for (String tag : tags) {
            if (!type.hasTag(tag)) {
                return false;
            }
        }
        if (states != null && !states.contains(r.state())) {
            return false;
        }
        if (within && distanceSq(r, withinX, withinZ) > withinRadiusSq) {
            return false;
        }
        if (unclaimed && r.claimedBy() != null) {
            return false;
        }
        if (claimedBy != null && !claimedBy.equals(r.claimedBy())) {
            return false;
        }
        if (knownPlayer != null) {
            if (knownIds == null) {
                knownIds = knownLookup.apply(knownPlayer);
            }
            if (knownIds.contains(r.id()) == notKnown) {
                return false;
            }
        }
        return true;
    }
}
