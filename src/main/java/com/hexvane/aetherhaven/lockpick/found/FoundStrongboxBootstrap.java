package com.hexvane.aetherhaven.lockpick.found;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/** The found strongboxes part of the Lockpicking feature, called from {@code LockpickBootstrap}. */
public final class FoundStrongboxBootstrap {
    private FoundStrongboxBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        FoundStrongboxService.forgetMemory();
        core.getCodecRegistry(Interaction.CODEC)
            .register(FoundStrongboxUseInteraction.ID, FoundStrongboxUseInteraction.class, FoundStrongboxUseInteraction.CODEC);
        host.getEntityStoreRegistry().registerSystem(new FoundStrongboxBreakSystem());
        AetherhavenTestCommand.addFeatureCheck(new FoundStrongboxCheckCommand());
        AetherhavenTestCommand.addFeatureCheck(new FoundStrongboxSourcesCheckCommand());
    }

    @Nonnull
    public static GameTimeTickListener gameTimeListener() {
        return new GameTimeTickListener() {
            @Override
            public void onSmoothGameMinuteAdvanced(
                @Nonnull Store<EntityStore> store,
                @Nonnull World world,
                @Nonnull WorldTimeResource wtr,
                long prevEpochMinute,
                long newEpochMinute
            ) {
                world.execute(() -> FoundStrongboxDawn.minute(world, newEpochMinute));
            }
        };
    }

    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        StrongboxSourcesCatalog.reload(loader);
    }
}
