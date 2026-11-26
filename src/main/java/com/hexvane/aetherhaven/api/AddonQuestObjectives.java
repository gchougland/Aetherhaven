package com.hexvane.aetherhaven.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Hook: quest objectives counted by an addon. A town quest file in any pack may hold
 *
 * <pre>{"id": "catch", "kind": "addon", "type": "cozybugs.jars_held", "required": 3, "text": "Catch three bugs."}</pre>
 *
 * and the addon registers how far a player is: {@code register("cozybugs.jars_held", (objective, player, store) -> n)}.
 * The quest tracker and the Town Journal then show the step with its count, {@code (2/3)}, for the player looking,
 * and move on to the next step once the count is reached. The whole JSON object is handed to the provider, so it may
 * carry any fields of its own.
 *
 * <p><b>When it counts for good.</b> The count is the player's, read live. The step is written into the town's quest
 * progress when a player who meets it finishes the quest in dialogue ({@code complete_quest}), or when the addon
 * calls {@link #recheck}. A quest whose addon step is followed by a {@code dialogue_turn_in} needs nothing more. If
 * other kinds of steps follow it, call {@link #recheck} when your count may have changed, so those steps can begin.
 * Steps are written down in the quest's order: an addon step is never written while an earlier step is still open.
 *
 * <p><b>When the addon is gone.</b> A quest whose type nobody registered still loads. Its step shows a plain line
 * saying a mod is missing, never counts as done, and the quest cannot be finished until the addon is back. Nothing
 * throws.
 *
 * <p><b>Rules.</b> The provider runs on the world thread, up to twice a second per player while the quest is pinned
 * to the tracker: read only, be quick, never write the entity store. A provider that throws is logged once and
 * counts as 0. Types are namespaced and lower case, like dialogue types. Town quests only: in a player quest or a
 * world quest an addon step stays open (it never completes and never throws). Give every addon step an {@code id}.
 */
public final class AddonQuestObjectives {
    /** The objective {@code kind} that hands counting to an addon. */
    public static final String KIND = "addon";

    private static final Map<String, Provider> PROVIDERS = new ConcurrentHashMap<>();

    private AddonQuestObjectives() {}

    /** How far a player is on an objective of your type. */
    @FunctionalInterface
    public interface Provider {
        /**
         * @param objective the whole JSON object of the objective, with any fields the quest file gave it
         * @param player the player whose progress is asked for
         * @param store the entity store of the player's world
         * @return the count so far; the base compares it with the objective's {@code required}
         */
        int progress(@Nonnull JsonObject objective, @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store);
    }

    /**
     * What the base shows and decides for one addon objective.
     *
     * @param available false when no addon has registered the objective's type
     * @param current the provider's count, never below 0 (0 when unavailable or no player is known)
     * @param required the objective's {@code required}, at least 1
     */
    public record Progress(boolean available, int current, int required) {
        /** True when an addon answers for the type and the count is reached. */
        public boolean complete() {
            return available && current >= required;
        }

        /** The count as shown: never above {@code required}. */
        public int shown() {
            return Math.min(current, required);
        }
    }

    /**
     * Registers the provider for an objective type.
     *
     * @throws IllegalArgumentException when the type is not namespaced and lower case
     * @throws IllegalStateException when the type is already registered
     */
    @Nonnull
    public static AddonRegistration register(@Nonnull String type, @Nonnull Provider provider) {
        String id = AddonDialogue.checkType(type);
        Objects.requireNonNull(provider, "provider");
        if (PROVIDERS.putIfAbsent(id, provider) != null) {
            throw new IllegalStateException("Quest objective type " + id + " is already registered");
        }
        return () -> PROVIDERS.remove(id, provider);
    }

    /** Whether an addon answers for this objective type right now. */
    public static boolean isRegistered(@Nullable String type) {
        return type != null && PROVIDERS.containsKey(type.trim());
    }

    /**
     * Reads one addon objective for one player. Base use (tracker, journal, dialogue), and safe for addons to call.
     * Never throws and never writes.
     *
     * @param objective the objective's JSON; {@code type} names the provider and {@code required} the count
     * @param player the player looking, or null when nobody is (the count is then 0)
     */
    @Nonnull
    public static Progress read(
        @Nullable JsonObject objective, @Nullable Ref<EntityStore> player, @Nullable Store<EntityStore> store
    ) {
        int required = required(objective);
        String type = type(objective);
        Provider provider = type == null ? null : PROVIDERS.get(type);
        if (provider == null) {
            return new Progress(false, 0, required);
        }
        if (player == null || !player.isValid()) {
            return new Progress(true, 0, required);
        }
        try {
            return new Progress(true, Math.max(0, provider.progress(objective, player, store)), required);
        } catch (RuntimeException | LinkageError e) {
            AddonSafety.failed("quest objective " + type, provider, e);
            return new Progress(true, 0, required);
        }
    }

    /**
     * Writes down, for the player's town, every addon objective of its active quests that this player meets now, saves
     * the town when something changed and refreshes the quest tracker. Call it on the world thread from your own
     * event (after a catch, a craft, a delivery), never from a tick system and never from a provider.
     *
     * @return true when at least one objective was written down
     */
    public static boolean recheck(@Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store) {
        try {
            return com.hexvane.aetherhaven.quest.AddonObjectives.recheck(player, store);
        } catch (RuntimeException e) {
            AddonSafety.failed("quest objective recheck", AddonQuestObjectives.class, e);
            return false;
        }
    }

    @Nullable
    private static String type(@Nullable JsonObject objective) {
        JsonElement type = objective == null ? null : objective.get("type");
        if (type == null || !type.isJsonPrimitive()) {
            return null;
        }
        String value = type.getAsString().trim();
        return value.isEmpty() ? null : value;
    }

    private static int required(@Nullable JsonObject objective) {
        JsonElement required = objective == null ? null : objective.get("required");
        if (required == null || !required.isJsonPrimitive() || !required.getAsJsonPrimitive().isNumber()) {
            return 1;
        }
        return Math.max(1, required.getAsInt());
    }

    static void clearForTests() {
        PROVIDERS.clear();
    }
}
