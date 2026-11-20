package com.hexvane.aetherhaven.stables;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /ah test stables}: checks that the Stables building, the Stablemaster and the horse role loaded on this
 * server, and runs the sale rules on a scratch record. It changes no town, spends no gold and spawns nothing.
 */
public final class StablesCheckCommand extends AbstractAsyncCommand {
    public StablesCheckCommand() {
        super("stables", "Check the Stables building, the Stablemaster and the horse sale rules");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String text;
        try {
            text = "Stables check: PASS. " + run();
        } catch (IllegalStateException failed) {
            text = "Stables check: FAIL at " + failed.getMessage();
        } catch (RuntimeException broken) {
            text = "Stables check: FAIL at run: " + broken;
        }
        ctx.sendMessage(Message.raw(text));
        HytaleLogger.forEnclosingClass().atInfo().log(text);
        return CompletableFuture.completedFuture(null);
    }

    private static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }

    private static String run() {
        require(StablesService.available(), "feature", "the Stables pack is not loaded");
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        require(plugin != null, "plugin", "Aetherhaven is not running");
        var building = plugin.getConstructionCatalog().get(StablesPolicy.CONSTRUCTION_ID);
        require(building != null, "building", StablesPolicy.CONSTRUCTION_ID + " is not in the construction catalog");
        require(NPCPlugin.get().getIndex("Aetherhaven_Stablemaster") >= 0, "villager", "role Aetherhaven_Stablemaster did not load");
        require(NPCPlugin.get().getIndex(StablesPolicy.HORSE_ROLE) >= 0, "horse", "role " + StablesPolicy.HORSE_ROLE + " did not load");
        require(StablesPolicy.PRICE_GOLD > 0 && StablesPolicy.PRICE_GOLD % 5 == 0, "price", "not a multiple of five");

        TownStables scratch = new TownStables();
        UUID rider = new UUID(0L, 77L);
        for (int i = 0; i < StablesPolicy.MAX_HORSES_PER_PLAYER; i++) {
            require(
                StablesPolicy.check(true, scratch.horsesBought(rider), true, true) == StablesPolicy.Refusal.NONE,
                "rules", "horse " + (i + 1) + " was refused");
            scratch.recordHorse(rider);
        }
        require(
            StablesPolicy.check(true, scratch.horsesBought(rider), true, true) == StablesPolicy.Refusal.LIMIT_REACHED,
            "rules", "a third horse was allowed");
        require(
            StablesPolicy.check(true, 0, false, true) == StablesPolicy.Refusal.PADDOCK_NOT_LOADED,
            "rules", "a sale went ahead with the paddock unloaded");
        return "plot_stables, the Stablemaster and " + StablesPolicy.HORSE_ROLE + " loaded; a horse costs "
            + StablesPolicy.PRICE_GOLD + " gold, " + StablesPolicy.MAX_HORSES_PER_PLAYER + " per player per town.";
    }
}
