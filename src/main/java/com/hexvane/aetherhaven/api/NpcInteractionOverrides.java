package com.hexvane.aetherhaven.api;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hook H1: lets an addon replace what pressing the interact key on an Aetherhaven villager does, for one player and
 * one villager at a time. A provider either answers with an {@link Answer} (its own prompt and its own action) or
 * declines with {@code null}, and the villager behaves as it always has. The first provider that answers wins.
 *
 * <p>The base asks in two places: the villager's prompt ({@code ActionSetAetherhavenInteractable}, every NPC tick for
 * every player in reach) and the interaction itself ({@code ActionOpenAetherhavenDialogue}). A captive tied up at a
 * rescue camp always keeps its "cut loose" prompt; providers are asked only after that.
 *
 * <p><b>An addon may</b> read components of the player and the villager, read town records, and decide quickly.
 * <b>It must not</b> write the entity store, spawn or remove entities, open pages or send messages from
 * {@link Provider#offer}: it runs inside the NPC tick, many times a second. Do that work in {@link Action#run}, which
 * the base calls later on the world thread (through {@code world.execute}) outside store processing, and after which
 * the villager is returned to idle. The hint key must be a full translation key whose text contains {@code {key}}
 * (the native key prompt). A provider that throws is logged once and treated as declining. Safe to call from any
 * plugin's classloader and any thread.
 */
public final class NpcInteractionOverrides {
    private static final ProviderList<Provider> PROVIDERS = new ProviderList<>();

    private NpcInteractionOverrides() {}

    /** What to do instead of the villager's dialogue. */
    @FunctionalInterface
    public interface Action {
        /** Runs on the world thread outside store processing; may write the store, open pages and message players. */
        void run(@Nonnull Ref<EntityStore> player, @Nonnull Ref<EntityStore> villager, @Nonnull Store<EntityStore> store);
    }

    /** An answer: the prompt to show (full translation key containing {@code {key}}) and the action to run. */
    public record Answer(@Nonnull String hintKey, @Nonnull Action action) {
        public Answer {
            Objects.requireNonNull(hintKey, "hintKey");
            Objects.requireNonNull(action, "action");
        }
    }

    @FunctionalInterface
    public interface Provider {
        /** Your answer for this player and villager, or null to decline. Read only; called every NPC tick. */
        @Nullable
        Answer offer(@Nonnull Ref<EntityStore> player, @Nonnull Ref<EntityStore> villager, @Nonnull Store<EntityStore> store);
    }

    @Nonnull
    public static AddonRegistration register(@Nonnull Provider provider) {
        return PROVIDERS.add(provider);
    }

    /** The first answer any provider gives, or null when none does (always null with nothing registered). */
    @Nullable
    public static Answer find(
        @Nonnull Ref<EntityStore> player, @Nonnull Ref<EntityStore> villager, @Nonnull Store<EntityStore> store
    ) {
        if (PROVIDERS.isEmpty()) {
            return null;
        }
        for (Provider provider : PROVIDERS.snapshot()) {
            try {
                Answer answer = provider.offer(player, villager, store);
                if (answer != null) {
                    return answer;
                }
            } catch (RuntimeException | LinkageError e) {
                AddonSafety.failed("NPC interaction override", provider, e);
            }
        }
        return null;
    }

    /** Runs an answer's action, treating a throw like any other addon failure. Base use only. */
    public static void runGuarded(
        @Nonnull Answer answer,
        @Nonnull Ref<EntityStore> player,
        @Nonnull Ref<EntityStore> villager,
        @Nonnull Store<EntityStore> store
    ) {
        try {
            answer.action().run(player, villager, store);
        } catch (RuntimeException | LinkageError e) {
            AddonSafety.failed("NPC interaction action", answer.action(), e);
        }
    }

    /** The prompt the villager shows: the first override's hint, or {@code defaultHint} when none answers. */
    @Nullable
    public static String hintOr(
        @Nullable String defaultHint,
        @Nonnull Ref<EntityStore> player,
        @Nonnull Ref<EntityStore> villager,
        @Nonnull Store<EntityStore> store
    ) {
        Answer answer = find(player, villager, store);
        return answer == null ? defaultHint : answer.hintKey();
    }

    static void clearForTests() {
        PROVIDERS.clear();
    }
}
