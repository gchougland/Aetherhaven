package com.hexvane.aetherhaven.post;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The post's record in the player's own file ("AetherhavenPost"), and the commit point of every move between a bag and
 * the custody ledger. The engine saves the inventory and this component in one document, replaced whole (see
 * {@code _notes/v5/post/SAVE_SPIKE.md}), so "the stacks left" and "this id left me" land on disk together or not at all.
 *
 * <ul>
 *   <li>{@link #outbox()}: ids of {@link Custody.Entry entries} whose stacks this player handed over (send, step 3).</li>
 *   <li>{@link #received()}: claim ids ({@link Custody.Entry#claimId}) whose goods this player was given (claim, step 3).</li>
 *   <li>{@link #blocked()}: players this player takes no letters from. Mirror every change into
 *       {@link PlayerDirectory#setBlocked}, which is what a send checks while the recipient is offline.</li>
 *   <li>{@link #marks()}: commit marks for a feature's own two-phase record that is not a custody entry (design A.7:
 *       leased shop listings use "the custody pattern with the listing as the record"). Use ids prefixed with the
 *       feature's package ({@code tenancy.listing:<id>}). The post never reads or prunes them; the feature does.</li>
 * </ul>
 * Only ledger ids go in {@code outbox} and {@code received}: join recovery prunes those.
 *
 * <p>Touch it only on the player's world thread, and change the inventory and this component in the same task, then
 * call {@link PlayerFileCommit#writeNow}. Outside a tick use {@link #ensure}; inside a ticking system use the
 * CommandBuffer. {@link PostBootstrap} prunes settled ids on the first ready of every connection.
 */
public final class PlayerPostState implements Component<EntityStore> {
    @Nonnull
    public static final BuilderCodec<PlayerPostState> CODEC = BuilderCodec.builder(PlayerPostState.class, PlayerPostState::new)
        .append(new KeyedCodec<>("Outbox", Codec.STRING_ARRAY), (c, v) -> c.outbox = toSet(v), c -> toArray(c.outbox))
        .add()
        .append(new KeyedCodec<>("Received", Codec.STRING_ARRAY), (c, v) -> c.received = toSet(v), c -> toArray(c.received))
        .add()
        .append(new KeyedCodec<>("Blocked", Codec.STRING_ARRAY), (c, v) -> c.blocked = toSet(v), c -> toArray(c.blocked))
        .add()
        .append(new KeyedCodec<>("Marks", Codec.STRING_ARRAY), (c, v) -> c.marks = toSet(v), c -> toArray(c.marks))
        .add()
        .build();

    @Nullable
    private static volatile ComponentType<EntityStore, PlayerPostState> componentType;

    private Set<String> outbox = new LinkedHashSet<>();
    private Set<String> received = new LinkedHashSet<>();
    /** UUID strings. */
    private Set<String> blocked = new LinkedHashSet<>();
    private Set<String> marks = new LinkedHashSet<>();

    public PlayerPostState() {}

    /** Called once from {@link PostBootstrap#register}, whatever features are switched on (shops and mail both use it). */
    static void register(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        componentType = registry.registerComponent(PlayerPostState.class, "AetherhavenPost", CODEC);
    }

    /** The component type; throws before plugin setup registered it. */
    @Nonnull
    public static ComponentType<EntityStore, PlayerPostState> getComponentType() {
        ComponentType<EntityStore, PlayerPostState> type = componentType;
        if (type == null) {
            throw new IllegalStateException("PlayerPostState is not registered yet");
        }
        return type;
    }

    /** The player's component, added empty when missing. World thread, outside a tick system. */
    @Nonnull
    public static PlayerPostState ensure(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player) {
        return store.ensureAndGetComponent(player, getComponentType());
    }

    /** The player's component, or null when they have none yet (nothing was ever sent or claimed). */
    @Nullable
    public static PlayerPostState getOrNull(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player) {
        return store.getComponent(player, getComponentType());
    }

    @Nonnull
    public Set<String> outbox() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(outbox));
    }

    @Nonnull
    public Set<String> received() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(received));
    }

    @Nonnull
    public Set<UUID> blocked() {
        Set<UUID> out = new LinkedHashSet<>();
        for (String s : blocked) {
            try {
                out.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {
                // A damaged id is skipped.
            }
        }
        return Collections.unmodifiableSet(out);
    }

    public void addOutbox(@Nonnull String entryId) {
        outbox.add(entryId);
    }

    public void removeOutbox(@Nonnull String entryId) {
        outbox.remove(entryId);
    }

    public void addReceived(@Nonnull String claimId) {
        received.add(claimId);
    }

    public void removeReceived(@Nonnull String claimId) {
        received.remove(claimId);
    }

    /** @return true when the list changed */
    public boolean block(@Nonnull UUID player) {
        return blocked.add(player.toString());
    }

    /** @return true when the list changed */
    public boolean unblock(@Nonnull UUID player) {
        return blocked.remove(player.toString());
    }

    @Nonnull
    public Set<String> marks() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(marks));
    }

    public boolean hasMark(@Nonnull String mark) {
        return marks.contains(mark);
    }

    public void addMark(@Nonnull String mark) {
        marks.add(mark);
    }

    public void removeMark(@Nonnull String mark) {
        marks.remove(mark);
    }

    /** Drops the ids recovery found settled. */
    public void prune(@Nonnull Custody.Recovery recovery) {
        outbox.removeAll(recovery.pruneOutbox());
        received.removeAll(recovery.pruneReceived());
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        PlayerPostState copy = new PlayerPostState();
        copy.outbox = new LinkedHashSet<>(outbox);
        copy.received = new LinkedHashSet<>(received);
        copy.blocked = new LinkedHashSet<>(blocked);
        copy.marks = new LinkedHashSet<>(marks);
        return copy;
    }

    @Nonnull
    private static Set<String> toSet(@Nullable String[] values) {
        Set<String> out = new LinkedHashSet<>();
        if (values != null) {
            for (String v : values) {
                if (v != null && !v.isBlank()) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    @Nonnull
    private static String[] toArray(@Nonnull Set<String> values) {
        return values.toArray(new String[0]);
    }
}
