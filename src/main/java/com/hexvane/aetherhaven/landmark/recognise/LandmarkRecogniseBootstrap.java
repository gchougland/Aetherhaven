package com.hexvane.aetherhaven.landmark.recognise;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import javax.annotation.Nonnull;

/**
 * Recognising vanilla ruins and placing the claim socket. Called once from {@code LandmarksBootstrap.register}; owned
 * by one stage 3 role.
 *
 * <p>What is registered here does nothing while the Landmarks feature is off, and nothing while it is on but no chunk
 * section holding a ruin's key blocks is loaded: {@link RuinSectionWatchSystem} asks each arriving section's palette
 * one question and returns, and {@link RuinRecognitionTickSystem} returns at once while nothing is queued.
 */
public final class LandmarkRecogniseBootstrap {
    private LandmarkRecogniseBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {
        core.getCodecRegistry(Interaction.CODEC).register(
            LandmarkSockets.USE_INTERACTION_ID, LandmarkSocketUseInteraction.class, LandmarkSocketUseInteraction.CODEC);
        host.getChunkStoreRegistry().registerSystem(new RuinSectionWatchSystem());
        host.getChunkStoreRegistry().registerSystem(new RuinRecognitionTickSystem());
        LandmarkRegistry.addForgetListener((world, record) -> {
            RuinRecognition.forgotten(world, record);
            // One world task later: a claimed landmark's outpost is given up on the forgotten event, which puts the
            // socket back in its cell. Only then can the floor block the socket replaced be put back too.
            world.execute(() -> SocketPlacer.restore(world, record));
        });
    }
}
