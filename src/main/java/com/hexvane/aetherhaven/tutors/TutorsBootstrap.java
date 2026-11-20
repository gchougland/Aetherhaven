package com.hexvane.aetherhaven.tutors;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.ui.QuestJournalPage;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Villager tutorials feature. The plugin calls these three methods; keep their signatures. */
public final class TutorsBootstrap {
    /** Dialogue action: close the dialogue and open the Town Journal's guide at a topic. */
    public static final String ACTION_OPEN_GUIDE = "open_guide";
    /** Shown when neither the action nor the villager's kind names a topic. */
    static final String FALLBACK_TOPIC = "villagers";

    private TutorsBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getDialogueActionRegistry().register(ACTION_OPEN_GUIDE, TutorsBootstrap::openGuide);
        AetherhavenTestCommand.addFeatureCheck(new TutorsTestCheck());
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        TutorTopics.reload(loader);
    }

    /** The topic an {@code open_guide} action opens: its own {@code topic}, else the villager kind's, else the hub. */
    @Nonnull
    static String resolveTopic(@Nonnull JsonObject action, @Nullable String villagerKind) {
        JsonElement explicit = action.get("topic");
        if (explicit != null && explicit.isJsonPrimitive() && !explicit.getAsString().isBlank()) {
            return explicit.getAsString().trim();
        }
        String mapped = TutorTopics.topicFor(villagerKind);
        return mapped != null ? mapped : FALLBACK_TOPIC;
    }

    private static void openGuide(
        @Nonnull JsonObject action,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out,
        @Nullable Ref<EntityStore> npcRef
    ) {
        out.setCloseDialogue(true);
        if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.VILLAGER_TUTORS)) {
            return;
        }
        String kind = null;
        if (npcRef != null && npcRef.isValid()) {
            TownVillagerBinding binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
            if (binding != null) {
                kind = binding.getKind();
            }
        }
        String topic = resolveTopic(action, kind);
        out.setAfterClose(() -> {
            if (!playerRef.isValid()) {
                return;
            }
            PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
            if (pr != null) {
                QuestJournalPage.openGuide(playerRef, store, pr, topic);
            }
        });
    }
}
