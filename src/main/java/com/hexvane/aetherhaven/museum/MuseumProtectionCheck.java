package com.hexvane.aetherhaven.museum;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3i;

/**
 * {@code /ah test museumprotect}, typed by a player standing in a town's galleries. Raises the three block events a
 * player's digging, breaking and building raise, for that player and the first display of the layout, through the
 * store as the engine does, and says which of them the galleries cancelled. Nothing in the world changes: an event
 * that is not cancelled is only reported, never carried out.
 */
final class MuseumProtectionCheck extends AbstractAsyncCommand {
    static final String PREFIX = "Museum protection check: ";
    private static final String DISPLAY_BLOCK = "Aetherhaven_Museum_Plinth";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    MuseumProtectionCheck() {
        super("museumprotect", "Walk-in Museum: are a player's dig, break and build events cancelled in the galleries");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        Ref<EntityStore> player = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
        if (player == null || !player.isValid()) {
            say(ctx, PREFIX + "FAIL at setup: type this as a player inside the galleries.");
            return CompletableFuture.completedFuture(null);
        }
        World world = player.getStore().getExternalData().getWorld();
        return CompletableFuture.runAsync(() -> run(ctx, world, player), world);
    }

    /** The galleries' own thread, outside any ticking system. */
    private static void run(CommandContext ctx, World world, Ref<EntityStore> player) {
        if (!player.isValid() || !MuseumInteriorService.isInterior(world)) {
            say(ctx, PREFIX + "FAIL at setup: the caller is not inside a town's galleries.");
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Player entity = store.getComponent(player, Player.getComponentType());
        List<MuseumInteriorLayout.Slot> slots = MuseumInteriorLayout.current().slots();
        BlockType display = BlockType.getAssetMap().getAsset(DISPLAY_BLOCK);
        if (entity == null || slots.isEmpty() || display == null) {
            say(ctx, PREFIX + "FAIL at setup: no player entity, no display in the layout, or no " + DISPLAY_BLOCK + " block in this game.");
            return;
        }
        MuseumInteriorLayout.Slot slot = slots.getFirst();
        BreakBlockEvent breaking = new BreakBlockEvent(ItemStack.EMPTY, new Vector3i(slot.x(), slot.y(), slot.z()), display);
        store.invoke(player, breaking);
        DamageBlockEvent digging = new DamageBlockEvent(ItemStack.EMPTY, new Vector3i(slot.x(), slot.y(), slot.z()), display, 0f, 1f);
        store.invoke(player, digging);
        // Three cells above the display: free air in every room.
        PlaceBlockEvent building = new PlaceBlockEvent(new ItemStack("Rock_Stone", 1), new Vector3i(slot.x(), slot.y() + 3, slot.z()), RotationTuple.NONE);
        store.invoke(player, building);

        boolean ruleBlocks = MuseumInteriorProtection.blocked(store, player);
        boolean allCancelled = breaking.isCancelled() && digging.isCancelled() && building.isCancelled();
        boolean noneCancelled = !breaking.isCancelled() && !digging.isCancelled() && !building.isCancelled();
        boolean asTheRuleSays = ruleBlocks ? allCancelled : noneCancelled;
        say(ctx, PREFIX + (asTheRuleSays ? "PASS" : "FAIL") + ". Game mode " + entity.getGameMode()
            + "; the rule says this player " + (ruleBlocks ? "may NOT" : "may") + " change the galleries. Events raised at the display "
            + slot.x() + " " + slot.y() + " " + slot.z() + " (" + slot.itemId() + "): break cancelled=" + breaking.isCancelled()
            + ", dig cancelled=" + digging.isCancelled() + ", build cancelled=" + building.isCancelled()
            + ". Nothing was broken or placed by this check.");
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw(text));
        LOG.atInfo().log(text);
    }
}
