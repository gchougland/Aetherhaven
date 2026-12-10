package com.hexvane.aetherhaven.stables;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hexvane.aetherhaven.stables.mount.MountAdminCommand;
import com.hexvane.aetherhaven.stables.mount.MountStat;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRecord;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRegistry;
import com.hexvane.aetherhaven.stables.track.HorseTrackCatalog;
import com.hexvane.aetherhaven.stables.track.HorseTrackSystem;
import com.hexvane.aetherhaven.stables.track.HorseTrainingService;
import com.hexvane.aetherhaven.stables.track.TrainingSession;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hexvane.aetherhaven.stables.mount.MountTypeCatalog;
import com.hexvane.aetherhaven.stables.mount.MountWhistleInteraction;
import com.hexvane.aetherhaven.stables.mount.OwnedMountComponent;
import com.hexvane.aetherhaven.stables.mount.OwnedMountSystems;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Horse Stables feature. The plugin calls these three methods; keep their signatures. */
public final class StablesBootstrap {
    /** Dialogue action that sells a horse. The Stablemaster uses it. */
    public static final String DIALOGUE_BUY = "buy_horse";
    /** The interaction a mount whistle runs. */
    public static final String WHISTLE_INTERACTION = "AetherhavenMountWhistle";
    /** Dialogue condition: the player already owns a horse. */
    public static final String CONDITION_OWNS_HORSE = "player_owns_horse";
    /** Dialogue condition: {@code stat}'s next lesson is {@code level} (the horse is at level - 1). */
    public static final String CONDITION_LESSON = "horse_next_lesson";
    /** Dialogue condition: every stat of the player's horse is trained to the top. */
    public static final String CONDITION_FULLY_TRAINED = "horse_fully_trained";
    /** Dialogue action: book the next lesson in {@code stat}. */
    public static final String DIALOGUE_TRAIN = "train_horse";
    /** Dialogue action: a free whistle for a rider who owns a horse and lost theirs. */
    public static final String DIALOGUE_WHISTLE = "replace_horse_whistle";
    /** Dialogue action: open the list of the rider's horses (choose the riding horse, sell one). */
    public static final String DIALOGUE_HERD = "open_horse_herd";

    private StablesBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getDialogueActionRegistry().register(DIALOGUE_BUY, (action, playerRef, store, out, npcRef) -> {
            out.setCloseDialogue(true);
            // The sale spends gold and spawns an entity, so it runs as its own world task. It is queued here, not
            // through the after-close hook: that hook is for opening a follow-up page and leaves the dialogue open,
            // where a second press would buy a second horse.
            // The rider designs the horse first and the designer's Buy runs the sale; without a designable model the
            // sale runs straight away.
            if (MountDesignerPage.shouldOpen(playerRef, store)) {
                out.setAfterClose(() -> MountDesignerPage.open(core, playerRef, store, npcRef));
            } else {
                store.getExternalData().getWorld().execute(() -> StablesService.buyHorse(core, playerRef, store, npcRef));
            }
        });
        core.getDialogueActionRegistry().register(DIALOGUE_WHISTLE, (action, playerRef, store, out, npcRef) -> {
            out.setCloseDialogue(true);
            store.getExternalData().getWorld().execute(() -> StablesService.replaceWhistle(playerRef, store));
        });
        core.getDialogueActionRegistry().register(DIALOGUE_HERD, (action, playerRef, store, out, npcRef) -> {
            out.setCloseDialogue(true);
            out.setAfterClose(() -> MountHerdPage.open(core, playerRef, store, npcRef));
        });
        AetherhavenTestCommand.addFeatureCheck(new StablesCheckCommand());
        // Owned mounts: several per rider and type, one of them the riding horse, called with a whistle, trained at the Stables.
        OwnedMountComponent.register(host.getEntityStoreRegistry());
        host.getEntityStoreRegistry().registerSystem(new OwnedMountSystems.OnLoad());
        host.getEntityStoreRegistry().registerSystem(new OwnedMountSystems.Rider());
        host.getEntityStoreRegistry().registerSystem(new OwnedMountSystems.Design());
        host.getEntityStoreRegistry().registerSystem(new OwnedMountSystems.OnDeath());
        core.getCodecRegistry(Interaction.CODEC)
            .register(WHISTLE_INTERACTION, MountWhistleInteraction.class, MountWhistleInteraction.CODEC);
        core.registerAetherhavenSubcommand(new MountAdminCommand());
        core.getDialogueConditionRegistry().register(CONDITION_OWNS_HORSE, (condition, player, store, npc) -> {
            var id = store.getComponent(player, com.hypixel.hytale.server.core.entity.UUIDComponent.getComponentType());
            return id != null && com.hexvane.aetherhaven.stables.mount.OwnedMountRegistry.get(id.getUuid(), StablesPolicy.MOUNT_TYPE) != null;
        });
        core.getDialogueConditionRegistry().register(CONDITION_LESSON, (condition, player, store, npc) -> {
            var record = horseOf(player, store);
            MountStat stat = condition.has("stat") ? MountStat.parse(condition.get("stat").getAsString()) : null;
            int level = condition.has("level") ? condition.get("level").getAsInt() : -1;
            return record != null && stat != null && record.level(stat) == level - 1;
        });
        core.getDialogueConditionRegistry().register(CONDITION_FULLY_TRAINED, (condition, player, store, npc) -> {
            var record = horseOf(player, store);
            var type = MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
            if (record == null || type == null) {
                return false;
            }
            for (MountStat stat : MountStat.values()) {
                var lessons = type.stat(stat);
                if (lessons != null && record.level(stat) < lessons.maxLevel()) {
                    return false;
                }
            }
            return true;
        });
        core.getDialogueActionRegistry().register(DIALOGUE_TRAIN, (action, playerRef, store, out, npcRef) -> {
            out.setCloseDialogue(true);
            MountStat stat = action.has("stat") ? MountStat.parse(action.get("stat").getAsString()) : null;
            if (stat == null) {
                return;
            }
            // Spends gold and changes worlds: its own world task, after the dialogue closes (see DIALOGUE_BUY).
            store.getExternalData().getWorld().execute(() -> HorseTrainingService.book(core, playerRef, store, npcRef, stat));
        });
        host.getEntityStoreRegistry().registerSystem(new HorseTrackSystem());
        com.hexvane.aetherhaven.plugin.AetherhavenFeatureBootstrap.registerShutdownHook(TrainingSession::clearAllForShutdown);
    }

    @Nullable
    private static OwnedMountRecord horseOf(@Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store) {
        var id = store.getComponent(player, com.hypixel.hytale.server.core.entity.UUIDComponent.getComponentType());
        return id == null ? null : OwnedMountRegistry.get(id.getUuid(), StablesPolicy.MOUNT_TYPE);
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return null;
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        MountTypeCatalog.reload(loader);
        HorseTrackCatalog.reload(loader);
    }
}
