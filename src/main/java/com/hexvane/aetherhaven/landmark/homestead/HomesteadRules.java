package com.hexvane.aetherhaven.landmark.homestead;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The decisions of a found house, with no engine types, so {@code HomesteadInviteTest} needs no server.
 *
 * <p>A homestead's saved block ({@code LandmarkRecord.homestead}) moves one way only: {@code waiting} (someone lives
 * here) to {@code moved} (they went to a town), or {@code vacant} from the start when no townsfolk was free. Nothing
 * ever sets it back to {@code waiting}, and a resident is chosen only for a record that has no block yet, so a
 * homestead gets one resident in its life.
 */
public final class HomesteadRules {
    public static final String STATE_WAITING = "waiting";
    public static final String STATE_MOVED = "moved";
    public static final String STATE_VACANT = "vacant";

    static final String KEY_STATE = "state";
    static final String KEY_CHARACTER = "character";
    static final String KEY_ENTITY = "entity";
    static final String KEY_FAVOUR_DONE = "favourDone";
    static final String KEY_FAVOUR_BY = "favourBy";
    static final String KEY_TOWN = "town";
    static final String KEY_MOVED_AT = "movedAt";
    /** Read by the map: the house stands empty. */
    public static final String KEY_VACANT = "vacant";

    private HomesteadRules() {}

    /** Why an invitation can or cannot go ahead, in the order they are checked. */
    public enum Invite {
        OK,
        /** Nobody lives here, or they already left: one resident ever. */
        NOBODY_HERE,
        /** The favour is not done yet. */
        FAVOUR_FIRST,
        /** The player belongs to no town. */
        NO_TOWN,
        /** The player may not bring residents into their town. */
        NO_PERMISSION,
        /** The town already has this townsfolk. */
        ALREADY_IN_TOWN,
        /** The town cannot take another resident now (food, housing quest, level). */
        NO_ROOM
    }

    /**
     * Picks who lives in a new homestead: a townsfolk no town in the world has checked out and no other homestead
     * holds, or null when there is none (the house is then vacant).
     *
     * @param eligible characters that may be drawn, in catalog order
     */
    @Nullable
    public static String pickResident(
        @Nonnull List<String> eligible, @Nonnull Set<String> checkedOutAnywhere, @Nonnull Set<String> heldByHomesteads,
        @Nonnull Random random
    ) {
        return pickResident(eligible, checkedOutAnywhere, heldByHomesteads, 0, random);
    }

    /**
     * As above, but leaves at least {@code keepFree} characters for the towns: found houses never take the last of the
     * pool, however many a player walks past. With fewer free than that the house stands empty.
     */
    @Nullable
    public static String pickResident(
        @Nonnull List<String> eligible, @Nonnull Set<String> checkedOutAnywhere, @Nonnull Set<String> heldByHomesteads,
        int keepFree, @Nonnull Random random
    ) {
        List<String> free = new ArrayList<>();
        for (String id : eligible) {
            String k = norm(id);
            if (!k.isEmpty() && !checkedOutAnywhere.contains(k) && !heldByHomesteads.contains(k)) {
                free.add(id);
            }
        }
        return free.size() <= Math.max(0, keepFree) ? null : free.get(random.nextInt(free.size()));
    }

    /**
     * Whether this homestead holds its character away from the towns: only while they wait, and never for a house
     * that a town's land has since taken in (it shows nowhere and nobody can reach its resident).
     */
    public static boolean holds(@Nullable JsonObject homestead, boolean insideTown) {
        return !insideTown && waiting(homestead);
    }

    /** The block for a new homestead: someone waiting, or vacant when {@code character} is null. */
    @Nonnull
    public static JsonObject fresh(@Nullable String character) {
        JsonObject o = new JsonObject();
        if (character == null) {
            o.addProperty(KEY_STATE, STATE_VACANT);
            o.addProperty(KEY_VACANT, true);
        } else {
            o.addProperty(KEY_STATE, STATE_WAITING);
            o.addProperty(KEY_CHARACTER, character);
            o.addProperty(KEY_FAVOUR_DONE, false);
        }
        return o;
    }

    /** The checks of an invitation, before anything changes. {@code admissionIssue} is the town's own refusal or null. */
    @Nonnull
    public static Invite invite(
        @Nullable JsonObject homestead,
        boolean hasTown,
        boolean mayInvite,
        boolean townHasCharacter,
        @Nullable String admissionIssue
    ) {
        if (!waiting(homestead)) {
            return Invite.NOBODY_HERE;
        }
        if (!favourDone(homestead)) {
            return Invite.FAVOUR_FIRST;
        }
        if (!hasTown) {
            return Invite.NO_TOWN;
        }
        if (!mayInvite) {
            return Invite.NO_PERMISSION;
        }
        if (townHasCharacter) {
            return Invite.ALREADY_IN_TOWN;
        }
        if (admissionIssue != null) {
            return Invite.NO_ROOM;
        }
        return Invite.OK;
    }

    /** The block after the resident left for a town: never anyone again. */
    @Nonnull
    public static JsonObject moved(@Nonnull JsonObject homestead, @Nonnull UUID town, long nowMs) {
        JsonObject o = homestead.deepCopy();
        o.addProperty(KEY_STATE, STATE_MOVED);
        o.addProperty(KEY_TOWN, town.toString());
        o.addProperty(KEY_MOVED_AT, nowMs);
        o.addProperty(KEY_VACANT, true);
        o.remove(KEY_ENTITY);
        return o;
    }

    /** The block with the favour done by this player. Only a waiting resident's favour can be done. */
    @Nonnull
    public static JsonObject favourDone(@Nonnull JsonObject homestead, @Nonnull UUID player) {
        JsonObject o = homestead.deepCopy();
        if (waiting(o)) {
            o.addProperty(KEY_FAVOUR_DONE, true);
            o.addProperty(KEY_FAVOUR_BY, player.toString());
        }
        return o;
    }

    /** Whether the house should have its resident standing in it: only while they wait. */
    public static boolean shouldStand(@Nullable JsonObject homestead) {
        return waiting(homestead) && character(homestead) != null;
    }

    public static boolean waiting(@Nullable JsonObject homestead) {
        return homestead != null && STATE_WAITING.equals(text(homestead, KEY_STATE)) && character(homestead) != null;
    }

    public static boolean favourDone(@Nullable JsonObject homestead) {
        return homestead != null && homestead.has(KEY_FAVOUR_DONE) && homestead.get(KEY_FAVOUR_DONE).getAsBoolean();
    }

    public static boolean vacant(@Nullable JsonObject homestead) {
        return homestead != null && homestead.has(KEY_VACANT) && homestead.get(KEY_VACANT).getAsBoolean();
    }

    @Nullable
    public static String character(@Nullable JsonObject homestead) {
        return homestead == null ? null : text(homestead, KEY_CHARACTER);
    }

    @Nullable
    public static String state(@Nullable JsonObject homestead) {
        return homestead == null ? null : text(homestead, KEY_STATE);
    }

    @Nullable
    public static UUID entity(@Nullable JsonObject homestead) {
        String s = homestead == null ? null : text(homestead, KEY_ENTITY);
        if (s == null) {
            return null;
        }
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Nonnull
    static JsonObject withEntity(@Nonnull JsonObject homestead, @Nullable UUID entity) {
        JsonObject o = homestead.deepCopy();
        if (entity == null) {
            o.remove(KEY_ENTITY);
        } else {
            o.addProperty(KEY_ENTITY, entity.toString());
        }
        return o;
    }

    /** The characters the given homestead blocks hold, lower case: those still waiting. */
    @Nonnull
    public static Set<String> held(@Nonnull Collection<JsonObject> homesteads) {
        Set<String> out = new java.util.HashSet<>();
        for (JsonObject h : homesteads) {
            if (waiting(h)) {
                out.add(norm(character(h)));
            }
        }
        return out;
    }

    @Nonnull
    static String norm(@Nullable String id) {
        return id == null ? "" : id.trim().toLowerCase(java.util.Locale.ROOT);
    }

    @Nullable
    private static String text(@Nonnull JsonObject o, @Nonnull String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) {
            return null;
        }
        String s = o.get(key).getAsString().trim();
        return s.isEmpty() ? null : s;
    }
}
