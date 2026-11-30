package com.hexvane.aetherhaven.landmark;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A landmark named by what it is rather than by id, as quests and dialogue write it (design 14.2):
 *
 * <pre>{"tag": "ruin", "state": ["WILD"], "near": "town", "maxDistance": 600, "known": "unknown", "bind": "fort"}</pre>
 *
 * <p>Fields, every one optional:
 * <ul>
 *   <li>{@code type}: a type id, or a list of them (any).</li>
 *   <li>{@code tag} or {@code tags}: a tag, or a list a landmark must all carry.</li>
 *   <li>{@code state}: a state or a list of states (any). Left out, any state.</li>
 *   <li>{@code near}: where distance is measured from: {@code town} (the charter, the default), {@code player} or
 *       {@code speaker} (the villager talking).</li>
 *   <li>{@code maxDistance}: blocks, measured flat. Left out, {@link #DEFAULT_MAX_DISTANCE}.</li>
 *   <li>{@code known}: {@code unknown} (not entered by the player), {@code known}, or {@code any} (the default).</li>
 *   <li>{@code claimed}: {@code unclaimed}, {@code town} (claimed by the player's town) or {@code any} (default).</li>
 *   <li>{@code bind}: the name the chosen landmark is remembered by. Not part of the match.</li>
 * </ul>
 * The nearest match wins. Landmarks inside towns and of types no pack defines never match. "None known yet" is a
 * normal answer: a landmark is known to the code only after a player has been near it.
 *
 * <p>Stage 8 may expose this through {@code api/AddonLandmarks}; it lives here so it carries no quest type.
 */
public final class LandmarkSelector {
    public static final double DEFAULT_MAX_DISTANCE = 1000.0;
    /** The binding a step uses when its file names none. */
    public static final String DEFAULT_BIND = "landmark";

    /** Where distance is measured from. */
    public enum Near {
        TOWN,
        PLAYER,
        SPEAKER
    }

    /** Whether the player must have entered it. */
    public enum Known {
        ANY,
        KNOWN,
        UNKNOWN
    }

    /** Whether it may be claimed already. */
    public enum Claimed {
        ANY,
        UNCLAIMED,
        TOWN
    }

    private final List<String> types;
    private final List<String> tags;
    @Nullable
    private final Set<LandmarkState> states;
    private final Near near;
    private final double maxDistance;
    private final Known known;
    private final Claimed claimed;
    private final String bind;
    private final boolean criteria;
    private final List<String> problems;

    private LandmarkSelector(
        List<String> types, List<String> tags, @Nullable Set<LandmarkState> states, Near near, double maxDistance,
        Known known, Claimed claimed, String bind, boolean criteria, List<String> problems
    ) {
        this.types = List.copyOf(types);
        this.tags = List.copyOf(tags);
        this.states = states == null ? null : Set.copyOf(states);
        this.near = near;
        this.maxDistance = maxDistance;
        this.known = known;
        this.claimed = claimed;
        this.bind = bind;
        this.criteria = criteria;
        this.problems = List.copyOf(problems);
    }

    /** Reads a selector. Never throws: what it cannot read is listed in {@link #problems()} and left out. */
    @Nonnull
    public static LandmarkSelector parse(@Nullable JsonObject json) {
        List<String> problems = new ArrayList<>();
        if (json == null) {
            return new LandmarkSelector(List.of(), List.of(), null, Near.TOWN, DEFAULT_MAX_DISTANCE, Known.ANY,
                Claimed.ANY, DEFAULT_BIND, false, problems);
        }
        List<String> types = strings(json, "type");
        List<String> tags = strings(json, "tag");
        tags.addAll(strings(json, "tags"));
        Set<LandmarkState> states = null;
        List<String> rawStates = strings(json, "state");
        if (!rawStates.isEmpty()) {
            states = EnumSet.noneOf(LandmarkState.class);
            for (String s : rawStates) {
                LandmarkState st = LandmarkState.parse(s);
                if (st == null) {
                    problems.add("unknown state " + s);
                } else {
                    states.add(st);
                }
            }
        }
        Near near = enumOf(Near.class, string(json, "near"), Near.TOWN, "near", problems);
        Known known = enumOf(Known.class, string(json, "known"), Known.ANY, "known", problems);
        Claimed claimed = enumOf(Claimed.class, string(json, "claimed"), Claimed.ANY, "claimed", problems);
        double max = DEFAULT_MAX_DISTANCE;
        JsonElement m = json.get("maxDistance");
        if (m != null && m.isJsonPrimitive() && m.getAsJsonPrimitive().isNumber()) {
            max = Math.max(0.0, m.getAsDouble());
        } else if (m != null) {
            problems.add("maxDistance is not a number");
        }
        String bind = string(json, "bind");
        boolean criteria = !types.isEmpty() || !tags.isEmpty() || states != null
            || json.has("near") || json.has("maxDistance") || json.has("known") || json.has("claimed");
        return new LandmarkSelector(types, tags, states, near, max, known, claimed,
            bind == null ? DEFAULT_BIND : bind, criteria, problems);
    }

    /** The binding name ({@link #DEFAULT_BIND} when the file named none). */
    @Nonnull
    public String bind() {
        return bind;
    }

    /** False when the JSON only names a binding: the step then refers to a landmark another step chose. */
    public boolean hasCriteria() {
        return criteria;
    }

    @Nonnull
    public Near near() {
        return near;
    }

    @Nonnull
    public Known known() {
        return known;
    }

    /** What could not be read, for the loader's warnings. */
    @Nonnull
    public List<String> problems() {
        return problems;
    }

    /**
     * Narrows a query to this selector.
     *
     * @param player the player asking, for {@code known}; with none, {@code known} other than {@code any} matches
     *     nothing
     * @param town the player's town, for {@code claimed: town}
     */
    @Nonnull
    public LandmarkQuery applyTo(@Nonnull LandmarkQuery query, @Nullable UUID player, @Nullable UUID town) {
        if (!types.isEmpty()) {
            query.type(types.toArray(String[]::new));
        }
        for (String tag : tags) {
            query.tag(tag);
        }
        if (states != null) {
            if (states.isEmpty()) {
                return LandmarkQuery.empty();
            }
            LandmarkState[] rest = states.stream().skip(1).toArray(LandmarkState[]::new);
            query.state(states.iterator().next(), rest);
        }
        switch (known) {
            case KNOWN -> {
                if (player == null) {
                    return LandmarkQuery.empty();
                }
                query.knownTo(player);
            }
            case UNKNOWN -> {
                if (player == null) {
                    return LandmarkQuery.empty();
                }
                query.unknownTo(player);
            }
            case ANY -> { }
        }
        switch (claimed) {
            case UNCLAIMED -> query.unclaimed();
            case TOWN -> {
                if (town == null) {
                    return LandmarkQuery.empty();
                }
                query.claimedBy(town);
            }
            case ANY -> { }
        }
        return query;
    }

    /**
     * The landmark this selector picks: the nearest match to {@code (x, z)} within {@link #maxDistance}. The same
     * query and point always pick the same one, so a preview shown before a quest starts names the landmark the
     * quest then binds.
     */
    @Nonnull
    public Optional<LandmarkRecord> pick(
        @Nonnull LandmarkQuery query, double x, double z, @Nullable UUID player, @Nullable UUID town
    ) {
        return applyTo(query, player, town).within(x, z, maxDistance).nearest(x, z);
    }

    @Nonnull
    private static List<String> strings(@Nonnull JsonObject json, @Nonnull String key) {
        List<String> out = new ArrayList<>();
        JsonElement e = json.get(key);
        if (e == null || e.isJsonNull()) {
            return out;
        }
        if (e.isJsonArray()) {
            JsonArray a = e.getAsJsonArray();
            for (JsonElement x : a) {
                if (x.isJsonPrimitive() && !x.getAsString().isBlank()) {
                    out.add(x.getAsString().trim());
                }
            }
        } else if (e.isJsonPrimitive() && !e.getAsString().isBlank()) {
            out.add(e.getAsString().trim());
        }
        return out;
    }

    @Nullable
    private static String string(@Nonnull JsonObject json, @Nonnull String key) {
        JsonElement e = json.get(key);
        return e != null && e.isJsonPrimitive() && !e.getAsString().isBlank() ? e.getAsString().trim() : null;
    }

    @Nonnull
    private static <E extends Enum<E>> E enumOf(
        @Nonnull Class<E> type, @Nullable String raw, @Nonnull E fallback, @Nonnull String field, @Nonnull List<String> problems
    ) {
        if (raw == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add("unknown " + field + " " + raw);
            return fallback;
        }
    }
}
