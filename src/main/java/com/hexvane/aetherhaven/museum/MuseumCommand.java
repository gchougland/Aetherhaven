package com.hexvane.aetherhaven.museum;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/**
 * {@code /ah museum}: opens the Museum page of the player's active town once that town has built one.
 * {@code /ah museum enter} and {@code /ah museum exit} are the command twins of the Museum Door.
 */
public final class MuseumCommand extends AbstractPlayerCommand {
    public MuseumCommand() {
        super("museum", "aetherhaven_museum.commands.museum.desc");
        this.setPermissionGroups("hytale:Adventurer");
        this.addSubCommand(new Enter());
        this.addSubCommand(new Exit());
    }

    @Override
    protected void execute(
        @Nonnull CommandContext context,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef,
        @Nonnull World world
    ) {
        MuseumService.open(ref, store, playerRef, true);
    }

    /**
     * Walks into the galleries of the town the player stands in (or their own town), like using the Door. Operators
     * and tests only: players walk in through the Door of the Museum building, or this would be a way out of any
     * fight from anywhere.
     */
    public static final class Enter extends AbstractPlayerCommand {
        public Enter() {
            super("enter", "aetherhaven_museum.commands.museum.enter.desc");
            this.setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext context,
            @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef,
            @Nonnull World world
        ) {
            if (MuseumInteriorService.isInterior(world)) {
                playerRef.sendMessage(Message.translation(MuseumService.LANG + "door.alreadyInside"));
                return;
            }
            world.execute(() -> {
                if (ref.isValid()) {
                    MuseumBlockUse.doorAtPlayer(world, ref, true);
                }
            });
        }
    }

    /** Leaves the galleries to where the player stood when they came in, like using the Door from inside. */
    public static final class Exit extends AbstractPlayerCommand {
        public Exit() {
            super("exit", "aetherhaven_museum.commands.museum.exit.desc");
            this.setPermissionGroups("hytale:Adventurer");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext context,
            @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef,
            @Nonnull World world
        ) {
            if (!MuseumInteriorService.isInterior(world)) {
                playerRef.sendMessage(Message.translation(MuseumService.LANG + "door.notInside"));
                return;
            }
            world.execute(() -> {
                if (ref.isValid()) {
                    MuseumBlockUse.doorAtPlayer(world, ref, false);
                }
            });
        }
    }
}
