package com.hexvane.aetherhaven.lockpick.found;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One strongbox standing in the world: where, what, who may open it, and the lock as far as it has been picked. Plain
 * fields for Gson. The lock is kept as its seed, its capacity when it was first cut and every press in order, so the
 * same lock is rebuilt exactly after a restart ({@link FoundStrongboxRules#replay}).
 */
public final class FoundStrongbox {
    public int x;
    public int y;
    public int z;
    @Nullable public String tier;
    @Nullable public String look;
    @Nullable public String source;
    public long seed;
    /** Wrong presses the lock forgives, fixed at the first press; 0 until then. */
    public int capacity;
    /** Every press so far, as pin then height. */
    @Nullable public List<Integer> presses;
    public boolean opened;
    /** The dawn-aligned game day it was opened; it crumbles at the next dawn. */
    public long openedDay;
    public long placedDay;
    /** Players who may open it first, until {@link #reservedUntilMs}. */
    @Nullable public List<String> reservedFor;
    public long reservedUntilMs;

    public FoundStrongbox() {}

    public FoundStrongbox(int x, int y, int z, @Nonnull String tier, @Nonnull String look, @Nonnull String source, long seed, long placedDay) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.tier = tier;
        this.look = look;
        this.source = source;
        this.seed = seed;
        this.placedDay = placedDay;
    }

    public boolean at(int bx, int by, int bz) {
        return x == bx && y == by && z == bz;
    }

    @Nonnull
    public List<Integer> pressesOrEmpty() {
        return presses == null ? List.of() : presses;
    }

    public void press(int pin, int height) {
        if (presses == null) {
            presses = new ArrayList<>();
        }
        presses.add(pin);
        presses.add(height);
    }

    @Nonnull
    public List<UUID> reservedPlayers() {
        List<UUID> out = new ArrayList<>();
        if (reservedFor != null) {
            for (String s : reservedFor) {
                try {
                    out.add(UUID.fromString(s));
                } catch (IllegalArgumentException ignored) {
                    // a broken entry reserves for nobody
                }
            }
        }
        return out;
    }

    @Nonnull
    public String key() {
        return x + "," + y + "," + z;
    }
}
