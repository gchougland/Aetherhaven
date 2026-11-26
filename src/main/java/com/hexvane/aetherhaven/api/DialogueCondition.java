package com.hexvane.aetherhaven.api;

import com.google.gson.JsonObject;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A dialogue condition an addon supplies (hook H13), named without any internal Aetherhaven type. Register it with
 * {@link AddonDialogue#registerCondition(String, DialogueCondition)}.
 *
 * <p>It runs while a dialogue page is built, on the world thread: read anything, write nothing.
 */
@FunctionalInterface
public interface DialogueCondition {
    /**
     * @param condition the whole JSON object of the condition, with any fields the dialogue file gave it
     * @param player the player in the dialogue
     * @param store the entity store of the player's world
     * @param npc the villager spoken to, or null when the dialogue has none
     */
    boolean test(
        @Nonnull JsonObject condition,
        @Nonnull Ref<EntityStore> player,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npc
    );
}