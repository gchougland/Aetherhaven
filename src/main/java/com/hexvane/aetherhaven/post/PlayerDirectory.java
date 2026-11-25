package com.hexvane.aetherhaven.post;

import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import java.util.function.UnaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Every player who has joined this server, by UUID, so features can find offline players by name (design 1.2). Saved
 * as the server-level file {@code <pluginData>/post/players.json} with {@link CustodyFile#writeAtomic}. Free of the game
 * engine. Get the live one from {@link PostBootstrap#directory()}; {@link PostBootstrap} records every player on every
 * {@code PlayerReadyEvent}, renames included, so features only read it (and mirror block lists into it).
 *
 * <p><b>Names.</b> Lookups ignore case. When more than one player has a name (one renamed away and has not joined
 * since, and another took it), {@link #find} picks the most recently seen and lists the rest, so a page can say "two
 * players have used this name; this one was last seen N days ago". A name nobody holds now still finds the player who
 * held it before, through their former names.
 *
 * <p><b>Threads.</b> Reads are safe from any thread. Writes run on the post IO thread and complete after the file is on
 * disk; never {@code join()} them on a world thread.
 */
public final class PlayerDirectory {
    /** Suggestions start after this many letters (design B.2). */
    public static final int MIN_SUGGEST_PREFIX = 3;

    /**
     * One player.
     *
     * @param uuid their id
     * @param name their name as last seen
     * @param lowerName the name in lower case (the lookup key)
     * @param firstSeen first ready on this server (epoch millis)
     * @param lastSeen latest ready (epoch millis)
     * @param townIds the towns they owned or belonged to when last seen, across loaded worlds
     * @param formerNames earlier names, lower case, oldest first
     * @param blocked players they block from writing to them (mirrored from {@code PlayerPostState.blocked})
     * @param counters named counts kept server-wide for this player (for example the Merchant's Record: weeks paid on
     *     time, weeks late); features choose their own keys, prefixed with their package ({@code tenancy.paidOnTime})
     */
    public record Entry(
        @Nonnull UUID uuid,
        @Nonnull String name,
        @Nonnull String lowerName,
        long firstSeen,
        long lastSeen,
        @Nonnull List<String> townIds,
        @Nonnull List<String> formerNames,
        @Nonnull Set<UUID> blocked,
        @Nonnull Map<String, Long> counters
    ) {
        public Entry {
            townIds = townIds == null ? List.of() : List.copyOf(townIds);
            formerNames = formerNames == null ? List.of() : List.copyOf(formerNames);
            blocked = blocked == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(blocked));
            counters = counters == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(counters));
        }

        /** A counter, 0 when never set. */
        public long counter(@Nonnull String key) {
            Long v = counters.get(key);
            return v == null ? 0L : v;
        }
    }

    /**
     * The result of a name lookup.
     *
     * @param best the player the name means: among those holding it now, the most recently seen; when nobody holds it
     *     now, the most recently seen of those who held it before
     * @param others the other players matched the same way, most recent first
     * @param former true when nobody holds the name now and {@code best} is a former holder
     */
    public record Lookup(@Nonnull Entry best, @Nonnull List<Entry> others, boolean former) {
        public Lookup {
            others = List.copyOf(others);
        }

        /** True when more than one player matched. */
        public boolean ambiguous() {
            return !others.isEmpty();
        }
    }

    /** The JSON root of {@code players.json}. */
    static final class Document {
        int version = 1;
        List<Entry> players = new ArrayList<>();
    }

    private static final Comparator<Entry> MOST_RECENT =
        Comparator.comparingLong(Entry::lastSeen).reversed().thenComparing(e -> e.uuid().toString());

    private final Path file;
    private final Executor io;
    private final LongSupplier clock;
    private volatile Map<UUID, Entry> players;

    private PlayerDirectory(@Nonnull Path file, @Nonnull Executor io, @Nonnull LongSupplier clock, @Nonnull Map<UUID, Entry> players) {
        this.file = file;
        this.io = io;
        this.clock = clock;
        this.players = Collections.unmodifiableMap(players);
    }

    /** Loads the directory (falling back to its {@code .bak}); empty when it was never written. */
    @Nonnull
    public static PlayerDirectory open(@Nonnull Path file, @Nonnull Executor io, @Nonnull LongSupplier clock) throws IOException {
        Document doc = CustodyFile.readWithBackup(file, bytes -> {
            Document d = CustodyFile.GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), Document.class);
            if (d == null) {
                throw new JsonParseException("empty document");
            }
            return d;
        });
        Map<UUID, Entry> map = new LinkedHashMap<>();
        if (doc != null && doc.players != null) {
            for (Entry e : doc.players) {
                if (e != null && e.uuid() != null && e.name() != null) {
                    map.put(e.uuid(), new Entry(e.uuid(), e.name(), lower(e.name()), e.firstSeen(), e.lastSeen(), e.townIds(),
                        e.formerNames(), e.blocked(), e.counters()));
                }
            }
        }
        return new PlayerDirectory(file, io, clock, map);
    }

    @Nonnull
    public static String lower(@Nonnull String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------------------------------------------------ reads

    @Nullable
    public Entry byUuid(@Nonnull UUID uuid) {
        return players.get(uuid);
    }

    /** The name a page should show for a player, or null when they never joined. */
    @Nullable
    public String nameOf(@Nonnull UUID uuid) {
        Entry e = players.get(uuid);
        return e == null ? null : e.name();
    }

    /** Every player, in the order they first joined. */
    @Nonnull
    public List<Entry> all() {
        return List.copyOf(players.values());
    }

    /** The player a typed name means, or null when no player ever had it. See {@link Lookup}. */
    @Nullable
    public Lookup find(@Nullable String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String key = lower(name);
        List<Entry> now = new ArrayList<>();
        List<Entry> before = new ArrayList<>();
        for (Entry e : players.values()) {
            if (e.lowerName().equals(key)) {
                now.add(e);
            } else if (e.formerNames().contains(key)) {
                before.add(e);
            }
        }
        List<Entry> pool = now.isEmpty() ? before : now;
        if (pool.isEmpty()) {
            return null;
        }
        pool.sort(MOST_RECENT);
        return new Lookup(pool.get(0), pool.subList(1, pool.size()), now.isEmpty());
    }

    /**
     * Current names starting with a prefix (case ignored), most recently seen first. Empty below
     * {@link #MIN_SUGGEST_PREFIX} letters.
     */
    @Nonnull
    public List<Entry> suggest(@Nullable String prefix, int limit) {
        if (prefix == null || prefix.trim().length() < MIN_SUGGEST_PREFIX || limit <= 0) {
            return List.of();
        }
        String key = lower(prefix);
        List<Entry> out = new ArrayList<>();
        for (Entry e : players.values()) {
            if (e.lowerName().startsWith(key)) {
                out.add(e);
            }
        }
        out.sort(MOST_RECENT);
        return out.size() > limit ? List.copyOf(out.subList(0, limit)) : out;
    }

    /** True when {@code recipient} blocks {@code sender} (works while the recipient is offline). */
    public boolean blocks(@Nonnull UUID recipient, @Nonnull UUID sender) {
        Entry e = players.get(recipient);
        return e != null && e.blocked().contains(sender);
    }

    /** Whole real days since the player was last seen, or -1 when never. */
    public long daysSinceSeen(@Nonnull UUID uuid) {
        Entry e = players.get(uuid);
        return e == null ? -1L : Math.max(0L, (clock.getAsLong() - e.lastSeen()) / 86_400_000L);
    }

    // ----------------------------------------------------------------------------------------------------------- writes

    /**
     * Records a player seen now (every ready): adds them on their first join, updates the last-seen time and towns,
     * and on a rename keeps the old name in {@link Entry#formerNames}.
     */
    @Nonnull
    public CompletableFuture<Entry> seen(@Nonnull UUID uuid, @Nonnull String name, @Nonnull Collection<String> townIds) {
        String clean = name.trim();
        List<String> towns = List.copyOf(townIds);
        return write(map -> {
            long now = clock.getAsLong();
            Entry old = map.get(uuid);
            Entry next;
            if (old == null) {
                next = new Entry(uuid, clean, lower(clean), now, now, towns, List.of(), Set.of(), Map.of());
            } else {
                List<String> former = new ArrayList<>(old.formerNames());
                String key = lower(clean);
                if (!old.lowerName().equals(key)) {
                    former.remove(old.lowerName());
                    former.add(old.lowerName());
                }
                former.remove(key);
                next = new Entry(uuid, clean, key, old.firstSeen(), now, towns, former, old.blocked(), old.counters());
            }
            map.put(uuid, next);
            return next;
        });
    }

    /** Mirrors a player's block list (call it whenever {@code PlayerPostState.blocked} changes). */
    @Nonnull
    public CompletableFuture<Entry> setBlocked(@Nonnull UUID uuid, @Nonnull Set<UUID> blocked) {
        Set<UUID> copy = Set.copyOf(blocked);
        return change(uuid, e -> new Entry(e.uuid(), e.name(), e.lowerName(), e.firstSeen(), e.lastSeen(), e.townIds(),
            e.formerNames(), copy, e.counters()));
    }

    /** Adds {@code delta} to one of a player's counters. */
    @Nonnull
    public CompletableFuture<Entry> addToCounter(@Nonnull UUID uuid, @Nonnull String key, long delta) {
        return change(uuid, e -> {
            Map<String, Long> counters = new LinkedHashMap<>(e.counters());
            counters.merge(key, delta, Long::sum);
            return new Entry(e.uuid(), e.name(), e.lowerName(), e.firstSeen(), e.lastSeen(), e.townIds(), e.formerNames(),
                e.blocked(), counters);
        });
    }

    /** Completes when every write queued before it has finished. */
    @Nonnull
    public CompletableFuture<Void> flush() {
        return CompletableFuture.runAsync(() -> {}, io);
    }

    // ---------------------------------------------------------------------------------------------------------- inside

    private interface Change<T> {
        T apply(Map<UUID, Entry> map);
    }

    @Nonnull
    private CompletableFuture<Entry> change(@Nonnull UUID uuid, @Nonnull UnaryOperator<Entry> rule) {
        return write(map -> {
            Entry e = map.get(uuid);
            if (e == null) {
                throw new IllegalStateException("Player " + uuid + " has never joined");
            }
            Entry next = rule.apply(e);
            map.put(uuid, next);
            return next;
        });
    }

    @Nonnull
    private <T> CompletableFuture<T> write(@Nonnull Change<T> change) {
        CompletableFuture<T> done = new CompletableFuture<>();
        try {
            io.execute(() -> {
                try {
                    Map<UUID, Entry> map = new LinkedHashMap<>(players);
                    T result = change.apply(map);
                    if (!map.equals(players)) {
                        Document doc = new Document();
                        doc.players = new ArrayList<>(map.values());
                        CustodyFile.writeAtomic(file, CustodyFile.GSON.toJson(doc).getBytes(StandardCharsets.UTF_8));
                        players = Collections.unmodifiableMap(map);
                    }
                    done.complete(result);
                } catch (Throwable t) {
                    done.completeExceptionally(t);
                }
            });
        } catch (RuntimeException rejected) {
            done.completeExceptionally(rejected);
        }
        return done;
    }
}
