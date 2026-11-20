package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The two interactions that open a museum screen and are not a display Use (DESIGN 3.6, 7.2): the Directory Stand
 * block and the pocket Collector's Ledger item. OWNER: m2-screens. Both types are registered in MuseumBootstrap in
 * B0 so block and item JSON can name them today; in B0 a Use does nothing.
 */
public final class MuseumScreenUse {
    /** Block interaction of {@code Aetherhaven_Museum_Directory_Stand}. */
    public static final String DIRECTORY_TYPE = "AetherhavenMuseumDirectoryUse";
    /** Item interaction of the pocket Collector's Ledger (item JSON by m2-art-furniture). */
    public static final String LEDGER_ITEM_TYPE = "AetherhavenMuseumLedgerItemUse";
    /** Native key prompt of the Directory Stand; the text is in aetherhaven_museum_fixtures_names.lang and contains {key}. */
    public static final String DIRECTORY_HINT = "aetherhaven_museum_fixtures_names.directory.hint";

    private MuseumScreenUse() {}

    /** World thread, after the interaction's own tick. m2-screens: open MuseumDirectoryPage for the interior's town. */
    static void directory(@Nonnull World world, @Nonnull Ref<EntityStore> player) {}

    /** World thread, after the interaction's own tick. m2-screens: open the Ledger (S3) for the holder's town, anywhere. */
    static void ledgerItem(@Nonnull World world, @Nonnull Ref<EntityStore> player) {}

    /** Use on the Directory Stand. */
    public static final class Directory extends SimpleBlockInteraction {
        @Nonnull
        public static final BuilderCodec<Directory> CODEC = BuilderCodec.builder(Directory.class, Directory::new, SimpleBlockInteraction.CODEC)
            .documentation("Museum Directory Stand: read the floor plan of the galleries.")
            .build();

        @Override
        protected void interactWithBlock(
            @Nonnull World world,
            @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull InteractionType type,
            @Nonnull InteractionContext context,
            @Nullable ItemStack itemInHand,
            @Nonnull Vector3i targetBlock,
            @Nonnull CooldownHandler cooldownHandler
        ) {
            if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.MUSEUM)) {
                return;
            }
            Ref<EntityStore> player = context.getEntity();
            if (type != InteractionType.Use || player == null) {
                context.getState().state = InteractionState.Failed;
                return;
            }
            // Never inside the interaction's own tick: pages are opened in a task afterwards.
            world.execute(() -> {
                if (player.isValid()) {
                    directory(world, player);
                }
            });
        }

        @Override
        protected void simulateInteractWithBlock(
            @Nonnull InteractionType interactionType,
            @Nonnull InteractionContext interactionContext,
            @Nullable ItemStack itemStack,
            @Nonnull World world,
            @Nonnull Vector3i vector3i
        ) {}
    }

    /** Use of the pocket Collector's Ledger item. */
    public static final class LedgerItem extends SimpleInstantInteraction {
        @Nonnull
        public static final BuilderCodec<LedgerItem> CODEC = BuilderCodec.builder(LedgerItem.class, LedgerItem::new, SimpleInstantInteraction.CODEC)
            .documentation("Collector's Ledger: open the museum ledger of the holder's town.")
            .build();

        @Override
        protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldownHandler) {
            if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.MUSEUM)) {
                return;
            }
            CommandBuffer<EntityStore> commandBuffer = context.getCommandBuffer();
            Ref<EntityStore> player = context.getEntity();
            if (commandBuffer == null || player == null) {
                context.getState().state = InteractionState.Failed;
                return;
            }
            World world = commandBuffer.getExternalData().getWorld();
            world.execute(() -> {
                if (player.isValid()) {
                    ledgerItem(world, player);
                }
            });
        }
    }
}
