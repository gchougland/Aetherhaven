package com.hexvane.aetherhaven.api;

import com.google.gson.JsonObject;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A dialogue action an addon supplies (hook H13), named without any internal Aetherhaven type. Register it with
 * {@link AddonDialogue#registerAction(String, DialogueAction)}.
 *
 * <p>It runs inside a page event on the world thread. It may change the addon's own data, the town record (then save
 * it), give or take items and message the player. To open another page or to spawn or remove entities, ask for the
 * dialogue to close and do the work in {@link DialogueOutcome#setAfterClose(Runnable)}.
 */
@FunctionalInterface
public interface DialogueAction {
    /**
     * @param action the whole JSON object of the action, with any fields the dialogue file gave it
     * @param player the player in the dialogue
     * @param store the entity store of the player's world
     * @param out what should happen to the dialogue after this action
     * @param npc the villager spoken to, or null when the dialogue has none
     */
    void run(
        @Nonnull JsonObject action,
        @Nonnull Ref<EntityStore> player,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueOutcome out,
        @Nullable Ref<EntityStore> npc
    );
}