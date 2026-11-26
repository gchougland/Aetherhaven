package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import java.util.UUID;
import org.joml.Vector3d;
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

    /** World thread, after the interaction's own tick: opens the Directory for the town whose galleries these are. */
    static void directory(@Nonnull World world, @Nonnull Ref<EntityStore> player) {
        Store<EntityStore> store = player.getStore();
        PlayerRef playerRef = store.getComponent(player, PlayerRef.getComponentType());
        if (playerRef == null) {
            return;
        }
        UUID townId = MuseumLedgerRules.townIdFromWorldName(world.getName());
        if (townId == null || town(townId) == null) {
            playerRef.sendMessage(Message.translation(MuseumService.LANG + "chat.noTown"));
            return;
        }
        MuseumDirectoryPage.open(player, store, playerRef, townId);
    }

    /** World thread, after the interaction's own tick: opens the Ledger (S3) for the holder's town, anywhere. */
    static void ledgerItem(@Nonnull World world, @Nonnull Ref<EntityStore> player) {
        Store<EntityStore> store = player.getStore();
        PlayerRef playerRef = store.getComponent(player, PlayerRef.getComponentType());
        if (playerRef != null) {
            MuseumService.open(player, store, playerRef, false, null);
        }
    }

    /** The town of these galleries, looked up in every loaded world (never by making a manager for the interior). */
    @Nullable
    static TownRecord town(@Nonnull UUID townId) {
        return AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
    }

    /** Pieces on show and places in one room of the plan: {shown, total}. A spare place is not counted. */
    @Nonnull
    static int[] roomCount(@Nonnull MuseumPlanGenerator.Plan plan, @Nullable TownMuseum museum, @Nonnull String roomId) {
        int shown = 0;
        int total = 0;
        for (MuseumSeat seat : plan.seats()) {
            if (!seat.roomId().equals(roomId) || seat.itemId() == null) {
                continue;
            }
            total++;
            if (museum != null && museum.donation(seat.wingId(), seat.itemId()) != null) {
                shown++;
            }
        }
        return new int[] {shown, total};
    }

    /**
     * P15: walks the player to a room's doorway cell inside the galleries. Only inside the town's own interior, only
     * onto a free floor cell found by {@link MuseumLedgerRules#landing}; false (and a line) otherwise. World thread.
     */
    static boolean travel(
        @Nonnull World world, @Nonnull Ref<EntityStore> player, @Nonnull PlayerRef playerRef, @Nonnull UUID townId, @Nonnull String roomId
    ) {
        if (!townId.equals(MuseumLedgerRules.townIdFromWorldName(world.getName()))) {
            playerRef.sendMessage(Message.translation(MuseumDirectoryPage.U + "directory.outside"));
            return false;
        }
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        // m2-fix-guard (hunt2 rules 9): galleries built from another plan (a pack came or went while somebody was
        // inside) do not stand where the new plan's travel cells are; travel waits for the rebuild like a placing does.
        TownRecord home = town(townId);
        if (!plan.isEmpty() && home != null && MuseumInteriorService.stale(home.peekMuseum())) {
            playerRef.sendMessage(Message.translation("aetherhaven_museum_glue.rearranged"));
            return false;
        }
        MuseumPlanGenerator.Room room = plan.room(roomId);
        int[] spot = room == null ? null : MuseumLedgerRules.landing(plan.travelCell(roomId), (x, y, z) -> solidAt(world, x, y, z));
        if (room == null || spot == null) {
            playerRef.sendMessage(Message.translation(MuseumDirectoryPage.U + "directory.noFloor"));
            return false;
        }
        walkTo(world, player, spot);
        playerRef.sendMessage(Message.translation(MuseumDirectoryPage.U + "directory.travelled").param("room", roomName(room)));
        return true;
    }

    /** Sends the player to the middle of a floor cell found by {@link MuseumLedgerRules#landing}, keeping its facing. World thread. */
    static void walkTo(@Nonnull World world, @Nonnull Ref<EntityStore> player, @Nonnull int[] spot) {
        Store<EntityStore> store = player.getStore();
        TransformComponent transform = store.getComponent(player, TransformComponent.getComponentType());
        Rotation3f facing = transform == null ? new Rotation3f(Rotation3f.ZERO) : new Rotation3f(transform.getRotation());
        store.putComponent(player, Teleport.getComponentType(),
            Teleport.createForPlayer(world, new Vector3d(spot[0] + 0.5, spot[1], spot[2] + 0.5), facing));
    }

    /** 1 solid, 0 air, -1 not loaded. Interior thread. */
    static int solidAt(@Nonnull World world, int x, int y, int z) {
        var section = ChunkSectionBlockUtil.blockSectionAt(world, x, y, z);
        if (section == null) {
            return -1;
        }
        return section.get(x, y, z) == BlockType.EMPTY_ID ? 0 : 1;
    }

    @Nonnull
    static Message roomName(@Nonnull MuseumPlanGenerator.Room room) {
        return room.nameLangKey().isEmpty() ? Message.raw(room.id()) : Message.translation(room.nameLangKey());
    }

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
            @Nonnull ChunkGrid chunkGrid,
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
            @Nonnull ChunkGrid chunkGrid,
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
