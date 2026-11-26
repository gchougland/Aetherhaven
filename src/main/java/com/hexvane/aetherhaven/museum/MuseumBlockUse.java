package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The three Museum block interactions and what each one does. The interactions only check who pressed what; the work
 * runs right after as a task on the world's thread, where it may change entities and packs.
 */
public final class MuseumBlockUse {
    public static final String DISPLAY_TYPE = "AetherhavenMuseumDisplayUse";
    public static final String DOOR_TYPE = "AetherhavenMuseumDoorUse";
    public static final String CRATE_TYPE = "AetherhavenMuseumCrateUse";
    public static final String DISPLAY_HINT = "aetherhaven_museum.display.hint";
    public static final String DOOR_HINT = "aetherhaven_museum.door.hint";
    public static final String CRATE_HINT = "aetherhaven_museum.crate.hint";
    private static final String LANG = MuseumService.LANG;
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private MuseumBlockUse() {}

    // ------------------------------------------------------------------------------------------------ handlers

    /** World thread. A player used a display block (plinth, case, wall mount, tank, shelf) at this cell. */
    public static void display(@Nonnull World world, @Nonnull Ref<EntityStore> player, int x, int y, int z) {
        display(world, player, x, y, z, null, (short) -2);
    }

    /**
     * World thread. The same, with where the item in the player's hand is. A display takes its exhibit from the
     * hand only; with no hand given, nothing is taken at all.
     */
    public static void display(
        @Nonnull World world, @Nonnull Ref<EntityStore> player, int x, int y, int z, @Nullable ItemContainer handContainer, short handSlot
    ) {
        if (!player.isValid()) {
            return;
        }
        PlayerRef playerRef = player.getStore().getComponent(player, PlayerRef.getComponentType());
        if (playerRef == null) {
            return;
        }
        MuseumDonations.Donor donor = new MuseumDonations.PlayerDonor(player, playerRef, handContainer, handSlot);
        MuseumDonations.useDisplay(world, donor, x, y, z).exceptionally(error -> {
            LOG.atWarning().withCause(error).log("Museum: a display Use by %s failed", playerRef.getUsername());
            return null;
        });
    }

    /** World thread. A player used the donation crate. */
    public static void crate(@Nonnull World world, @Nonnull Ref<EntityStore> player) {
        MuseumDonations.Donor donor = donor(player);
        if (donor != null) {
            MuseumDonations.useCrate(world, donor).exceptionally(error -> {
                LOG.atWarning().withCause(error).log("Museum: a donation crate Use by %s failed", donor.name());
                return null;
            });
        }
    }

    /**
     * World thread. A player used the Door. Inside the galleries it leads back out to where they stood; in a town it
     * leads into that town's galleries. {@code x, z} is where the door (or, for the command, the player) stands.
     * With {@code requireBuilding} the town must have a completed Museum (the command twin; a real door is its own proof).
     */
    public static void door(@Nonnull World world, @Nonnull Ref<EntityStore> player, int x, int z, boolean requireBuilding) {
        door(world, player, x, z, requireBuilding, false);
    }

    /** The line a real Door gives where it stands outside every town's borders (decision D2). */
    public static final String DOOR_OUTSIDE = "aetherhaven_museum_guard.door.outsideTown";

    /**
     * The same, saying whether this is a real Door block. m2-fix-guard (hunt2 rules 3, decision D2): a real Door works
     * only where it stands inside the borders of a town that has a Museum and leads to that town's galleries; anywhere
     * else it refuses with one line (a crafted Door placed in the wild was a way out of any fight). The command twin
     * keeps its fallback to the player's own town.
     */
    public static void door(@Nonnull World world, @Nonnull Ref<EntityStore> player, int x, int z, boolean requireBuilding, boolean realDoor) {
        if (!player.isValid()) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        PlayerRef playerRef = store.getComponent(player, PlayerRef.getComponentType());
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (playerRef == null || plugin == null) {
            return;
        }
        if (MuseumInteriorService.isInterior(world)) {
            MuseumInteriorService.exit(world, player).whenComplete((done, error) -> {
                if (error != null) {
                    LOG.atWarning().withCause(error).log("Museum: %s could not leave %s", playerRef.getUsername(), world.getName());
                }
            });
            return;
        }
        if (!MuseumService.available()) {
            playerRef.sendMessage(Message.translation(LANG + "chat.unavailable"));
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownContainingBlock(world.getName(), x, z);
        if (town == null && realDoor) {
            playerRef.sendMessage(Message.translation(DOOR_OUTSIDE));
            LOG.atInfo().log("Museum: %s pressed a Door at %s,%s in %s outside every town's borders; refused", playerRef.getUsername(), x, z, world.getName());
            return;
        }
        if (town == null) {
            town = TownPlayerResolution.resolveActiveTown(world, store, player, tm);
        }
        if (town == null) {
            playerRef.sendMessage(Message.translation(LANG + "door.noTown"));
            return;
        }
        if ((requireBuilding || realDoor) && !MuseumService.hasMuseum(plugin, town)) {
            playerRef.sendMessage(Message.translation(realDoor ? DOOR_OUTSIDE : LANG + "chat.needBuilding"));
            if (realDoor) {
                LOG.atInfo().log("Museum: %s pressed a Door in town %s, which has no Museum; refused", playerRef.getUsername(), town.getTownId());
            }
            return;
        }
        // m2-life (DESIGN 4.4): the kill switch and the stacks owed to this player are settled at the Door.
        if (!MuseumInteriorLifecycle.atDoor(world, player, playerRef, town.getTownId())) {
            return;
        }
        MuseumInteriorService.enter(world, player, town.getTownId()).whenComplete((interior, error) -> {
            if (error != null) {
                LOG.atWarning().withCause(error).log("Museum: %s could not enter the galleries", playerRef.getUsername());
                playerRef.sendMessage(Message.translation(LANG + "door.failed"));
            }
        });
    }

    /** The command twins of the Door, for where the player stands. */
    public static void doorAtPlayer(@Nonnull World world, @Nonnull Ref<EntityStore> player, boolean requireBuilding) {
        TransformComponent transform = world.getEntityStore().getStore().getComponent(player, TransformComponent.getComponentType());
        if (transform != null) {
            door(world, player, (int) Math.floor(transform.getPosition().x), (int) Math.floor(transform.getPosition().z), requireBuilding);
        }
    }

    @Nullable
    private static MuseumDonations.Donor donor(@Nonnull Ref<EntityStore> player) {
        if (!player.isValid()) {
            return null;
        }
        PlayerRef playerRef = player.getStore().getComponent(player, PlayerRef.getComponentType());
        return playerRef == null ? null : new MuseumDonations.PlayerDonor(player, playerRef);
    }

    // ------------------------------------------------------------------------------------------------ interactions

    private abstract static class Base extends SimpleBlockInteraction {
        abstract void use(World world, Ref<EntityStore> player, Vector3i block);

        /** The same, knowing where the item in the player's hand is. Only the display cares. */
        void use(World world, Ref<EntityStore> player, Vector3i block, @Nullable ItemContainer handContainer, short handSlot) {
            use(world, player, block);
        }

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
            // The Door inside the galleries is the way out: it works even while the Museum pack is switched off.
            boolean wayOut = this instanceof Door && MuseumInteriorService.isInterior(world);
            if (!wayOut && SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.MUSEUM)) {
                return;
            }
            Ref<EntityStore> player = context.getEntity();
            if (type != InteractionType.Use || player == null) {
                context.getState().state = InteractionState.Failed;
                return;
            }
            Vector3i block = new Vector3i(targetBlock);
            // Where the item in the hand is, read now; the stack itself is read again when the work runs.
            ItemContainer handContainer = context.getHeldItemContainer();
            short handSlot = context.getHeldItemSlot();
            // Never inside the interaction's own tick: packs, entities and worlds are changed in a task afterwards.
            world.execute(() -> {
                if (player.isValid()) {
                    use(world, player, block, handContainer, handContainer == null ? (short) -2 : handSlot);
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

    /** Use on a display: donate the held or carried exhibit, or say what belongs here or who gave it. */
    public static final class Display extends Base {
        @Nonnull
        public static final BuilderCodec<Display> CODEC = BuilderCodec.builder(Display.class, Display::new, SimpleBlockInteraction.CODEC)
            .documentation("Museum display: place the exhibit that belongs here, or read about it.")
            .build();

        @Override
        void use(World world, Ref<EntityStore> player, Vector3i block) {
            display(world, player, block.x, block.y, block.z);
        }

        @Override
        void use(World world, Ref<EntityStore> player, Vector3i block, @Nullable ItemContainer handContainer, short handSlot) {
            display(world, player, block.x, block.y, block.z, handContainer, handSlot);
        }
    }

    /** Use on the Door: into the town's galleries, or back out. */
    public static final class Door extends Base {
        @Nonnull
        public static final BuilderCodec<Door> CODEC = BuilderCodec.builder(Door.class, Door::new, SimpleBlockInteraction.CODEC)
            .documentation("Museum door: enter the town's galleries, or leave them.")
            .build();

        @Override
        void use(World world, Ref<EntityStore> player, Vector3i block) {
            // The Museum building is the gate: a Door standing anywhere else does not open a town's galleries.
            door(world, player, block.x, block.z, true, true);
        }
    }

    /** Use on the donation crate: everything carried that the Museum lacks. */
    public static final class Crate extends Base {
        @Nonnull
        public static final BuilderCodec<Crate> CODEC = BuilderCodec.builder(Crate.class, Crate::new, SimpleBlockInteraction.CODEC)
            .documentation("Museum donation crate: donate everything carried that the Museum still lacks.")
            .build();

        @Override
        void use(World world, Ref<EntityStore> player, Vector3i block) {
            crate(world, player);
        }
    }
}
