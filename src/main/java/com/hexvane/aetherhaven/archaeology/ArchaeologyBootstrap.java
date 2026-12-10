package com.hexvane.aetherhaven.archaeology;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationCheckCommand;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationDialogue;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationProtection;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationService;
import com.hexvane.aetherhaven.archaeology.excavation.world.ExcavationStrokeInteraction;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.plugin.GameTimeTickListener;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.Instant;
import java.time.LocalDateTime;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Entry points of the Archaeology feature. The plugin calls these three methods; keep their signatures. */
public final class ArchaeologyBootstrap {
    /** The interaction the dig spot block runs when it is used. */
    public static final String DIG_INTERACTION_ID = "AetherhavenArchaeologyDig";
    /** The interaction every block of an excavation pit runs when it is used. */
    public static final String STROKE_INTERACTION_ID = "AetherhavenExcavationStroke";

    private ArchaeologyBootstrap() {}

    /**
     * Runs once during plugin setup, when the catalogs are still empty. Register components, systems, interaction
     * codecs, pages, commands and dialogue actions here.
     */
    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getCodecRegistry(Interaction.CODEC)
            .register(DIG_INTERACTION_ID, ArchaeologyDigInteraction.class, ArchaeologyDigInteraction.CODEC);
        core.getCodecRegistry(Interaction.CODEC)
            .register(STROKE_INTERACTION_ID, ExcavationStrokeInteraction.class, ExcavationStrokeInteraction.CODEC);
        host.getEntityStoreRegistry().registerSystem(new ExcavationProtection.Break());
        host.getEntityStoreRegistry().registerSystem(new ExcavationProtection.Place());
        ExcavationDialogue.register(core);
        AetherhavenTestCommand.addFeatureCheck(new ArchaeologyCheckCommand());
        AetherhavenTestCommand.addFeatureCheck(new ExcavationCheckCommand());
        AetherhavenTestCommand.addFeatureCheck(new DigMoundCheckCommand());
    }

    /** This feature's game-time listener, or null when it needs none. */
    @Nullable
    public static GameTimeTickListener createGameTimeListener(@Nonnull AetherhavenPlugin core) {
        return new GameTimeTickListener() {
            @Override
            public void onSmoothGameMinuteAdvanced(
                @Nonnull Store<EntityStore> store,
                @Nonnull World world,
                @Nonnull WorldTimeResource wtr,
                long prevEpochMinute,
                long newEpochMinute
            ) {
                world.execute(() -> {
                    DigSpotService.tick(world, core);
                    ExcavationService.tick(world, core);
                });
            }

            @Override
            public void onGameTimeDiscontinuity(
                @Nonnull Store<EntityStore> store,
                @Nonnull World world,
                @Nonnull WorldTimeResource wtr,
                @Nonnull Instant from,
                @Nonnull Instant to,
                @Nonnull LocalDateTime toDateTime,
                boolean backward
            ) {
                world.execute(() -> DigSpotService.tick(world, core));
            }
        };
    }

    /** Runs on every asset catalog reload: server start, /ah reload and a pack registering. Load this feature's JSON here. */
    public static void reloadCatalogs(@Nonnull ClassLoader loader) {
        ArchaeologyCatalog.reload(loader);
    }
}
