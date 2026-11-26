package com.hexvane.aetherhaven.landmark;

import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The landmarks a player has entered, per world (design 4.4). Saved with the player under
 * {@code "AetherhavenLandmarks"}; each entry is {@code <world name>|<landmark id>}. Cleared and claimed are per world
 * and live on the record; discovery is each player's own.
 *
 * <p>The component is registered whatever the feature switch says, so a player's saved discoveries survive the
 * feature being turned off and on again; while it is off nothing reads or writes it.
 */
public final class LandmarkDiscovery implements Component<EntityStore> {
    public static final String COMPONENT_ID = "AetherhavenLandmarks";

    @Nonnull
    public static final BuilderCodec<LandmarkDiscovery> CODEC = BuilderCodec.builder(LandmarkDiscovery.class, LandmarkDiscovery::new)
        .append(new KeyedCodec<>("Entered", Codec.STRING_ARRAY),
            (c, v) -> c.entered = v == null ? new LinkedHashSet<>() : new LinkedHashSet<>(Arrays.asList(v)),
            c -> c.entered.toArray(String[]::new))
        .add()
        .build();

    @Nullable
    private static volatile ComponentType<EntityStore, LandmarkDiscovery> componentType;
    /** Discoveries posted but not yet written to the store (the write waits for {@code world.execute}). */
    private static final ConcurrentHashMap<UUID, Set<String>> PENDING = new ConcurrentHashMap<>();

    private Set<String> entered = new LinkedHashSet<>();

    public LandmarkDiscovery() {}

    LandmarkDiscovery(@Nonnull Collection<String> entered) {
        this.entered = new LinkedHashSet<>(entered);
    }

    static void register(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        componentType = registry.registerComponent(LandmarkDiscovery.class, COMPONENT_ID, CODEC);
    }

    @Nullable
    public static ComponentType<EntityStore, LandmarkDiscovery> typeOrNull() {
        return componentType;
    }

    /** Every saved entry, read only. */
    @Nonnull
    public Set<String> entries() {
        return Collections.unmodifiableSet(entered);
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        return new LandmarkDiscovery(entered);
    }

    // ---- pure helpers ----

    @Nonnull
    static String entry(@Nonnull String worldName, @Nonnull UUID landmarkId) {
        return worldName + "|" + landmarkId;
    }

    /** The landmark ids among {@code entries} that belong to {@code worldName}. */
    @Nonnull
    static Set<UUID> idsIn(@Nonnull Collection<String> entries, @Nonnull String worldName) {
        Set<UUID> out = new LinkedHashSet<>();
        for (String e : entries) {
            int bar = e.lastIndexOf('|');
            if (bar <= 0 || !e.regionMatches(0, worldName, 0, bar) || bar != worldName.length()) {
                continue;
            }
            try {
                out.add(UUID.fromString(e.substring(bar + 1)));
            } catch (IllegalArgumentException ignored) {
                // A hand-edited entry: skip it.
            }
        }
        return out;
    }

    // ---- the API ----

    /** The landmark ids this player has entered in {@code worldName}. Empty when off or none. Player's world thread. */
    @Nonnull
    public static Set<UUID> knownIn(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nonnull String worldName) {
        ComponentType<EntityStore, LandmarkDiscovery> type = componentType;
        if (type == null || !LandmarksFeature.enabled() || !player.isValid()) {
            return Set.of();
        }
        LandmarkDiscovery d = store.getComponent(player, type);
        Set<String> all = new LinkedHashSet<>();
        if (d != null) {
            all.addAll(d.entered);
        }
        UUID uuid = playerUuid(store, player);
        Set<String> pending = uuid == null ? null : PENDING.get(uuid);
        if (pending != null) {
            all.addAll(pending);
        }
        return idsIn(all, worldName);
    }

    /**
     * The landmark ids of {@code world} known to the player with this UUID, when that player is online in this world;
     * empty otherwise (an offline player, or one in another world, knows nothing as far as a query in this world can
     * tell). World thread.
     */
    @Nonnull
    public static Set<UUID> knownIn(@Nonnull World world, @Nonnull UUID playerUuid) {
        for (PlayerRef playerRef : world.getPlayerRefs()) {
            if (!playerUuid.equals(playerRef.getUuid())) {
                continue;
            }
            Ref<EntityStore> ref = playerRef.getReference();
            return ref == null || !ref.isValid() ? Set.of() : knownIn(ref.getStore(), ref, world.getName());
        }
        return Set.of();
    }

    public static boolean knows(
        @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nonnull World world, @Nonnull UUID landmarkId
    ) {
        return knownIn(store, player, world.getName()).contains(landmarkId);
    }

    /**
     * Adds a landmark to the player's discoveries and posts {@link CuriosityEvents#LANDMARK_DISCOVERED} the first time.
     * Safe to call from a system: the store write waits for {@code world.execute}. World thread.
     *
     * @return true when this was the player's first time
     */
    public static boolean discover(
        @Nonnull World world, @Nonnull Ref<EntityStore> player, @Nonnull UUID playerUuid, @Nonnull LandmarkRecord landmark
    ) {
        LandmarkRegistry.requireWorldThread(world);
        ComponentType<EntityStore, LandmarkDiscovery> type = componentType;
        if (type == null || !LandmarksFeature.enabled() || !player.isValid()) {
            return false;
        }
        Store<EntityStore> store = player.getStore();
        if (knownIn(store, player, world.getName()).contains(landmark.id())) {
            return false;
        }
        String entry = entry(world.getName(), landmark.id());
        PENDING.computeIfAbsent(playerUuid, ignored -> ConcurrentHashMap.newKeySet()).add(entry);
        world.execute(() -> {
            Set<String> pending = PENDING.get(playerUuid);
            if (pending != null) {
                pending.remove(entry);
                if (pending.isEmpty()) {
                    PENDING.remove(playerUuid, pending);
                }
            }
            if (!player.isValid()) {
                return;
            }
            LandmarkDiscovery current = store.getComponent(player, type);
            Set<String> next = new LinkedHashSet<>(current == null ? Set.of() : current.entered);
            if (next.add(entry)) {
                store.putComponent(player, type, new LandmarkDiscovery(next));
            }
        });
        LandmarkRegistry.post(CuriosityEvents.LANDMARK_DISCOVERED, landmark, null, playerUuid);
        return true;
    }

    @Nullable
    private static UUID playerUuid(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player) {
        PlayerRef pr = store.getComponent(player, PlayerRef.getComponentType());
        return pr == null ? null : pr.getUuid();
    }
}
