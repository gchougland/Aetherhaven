package com.hexvane.aetherhaven.command;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.geode.GeodeChoiceRule;
import com.hexvane.aetherhaven.geode.GeodeCrack;
import com.hexvane.aetherhaven.geode.GeodeLootFiles;
import com.hexvane.aetherhaven.geode.GeodeLootTable;
import com.hexvane.aetherhaven.ui.GeodeOpenPage;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * Split-and-choose before any town has it: checks the three-pocket rules on a scratch bag with the loaded loot table,
 * then opens the geode screen with three pockets for the player who runs it (no fee, as at the geode anvil); with
 * {@code --mode=single}, the one-inside screen everyone has today. Gives three geodes to try with only when the player carries
 * none.
 */
final class AetherhavenGeodeChoiceTestCommand extends AbstractPlayerCommand {
    private final OptionalArg<String> mode = withOptionalArg("mode", "single for the one-inside screen", ArgTypes.STRING);

    AetherhavenGeodeChoiceTestCommand() {
        super("geodechoice", "Check split-and-choose and open the geode screen with three pockets");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef pr, World world) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Player player = store.getComponent(ref, Player.getComponentType());
        if (plugin == null || player == null) {
            return;
        }
        String result;
        try {
            result = "Geode choice check PASSED: " + check(GeodeLootFiles.loadTable(plugin));
        } catch (RuntimeException failed) {
            result = "Geode choice check FAILED: " + failed.getMessage();
        }
        ctx.sendMessage(Message.raw(result));
        HytaleLogger.forEnclosingClass().atInfo().log(result);

        CombinedItemContainer inv = InventoryComponent.getCombined(store, ref, InventoryComponent.ARMOR_HOTBAR_UTILITY_STORAGE);
        if (inv != null && inv.countItemStacks(s -> AetherhavenConstants.ITEM_GEODE.equals(s.getItemId())) == 0) {
            inv.addItemStack(new ItemStack(AetherhavenConstants.ITEM_GEODE, 3));
            ctx.sendMessage(Message.raw("You carried no geodes, so the check gave you 3 to try."));
        }
        boolean single = ctx.provided(mode) && "single".equalsIgnoreCase(ctx.get(mode).trim());
        player.getPageManager().openCustomPage(ref, store,
            new GeodeOpenPage(pr, false, single ? GeodeChoiceRule.SINGLE : GeodeChoiceRule.SPLIT_AND_CHOOSE));
    }

    /** The rules on a scratch bag: three rolls once, no reroll, one inside kept, a full bag refused untouched. */
    @Nonnull
    static String check(@Nonnull GeodeLootTable table) {
        require(GeodeChoiceRule.choices(null) == GeodeChoiceRule.SINGLE, "every town should still get one inside today");
        int[] rolls = {0};
        java.util.function.Supplier<ItemStack> roll = () -> {
            rolls[0]++;
            return table.rollStack();
        };
        GeodeCrack.Purse free = new GeodeCrack.Purse() {
            @Override public boolean pay(int cost) { return true; }
            @Override public void refund() {}
        };
        List<ItemStack> dropped = new ArrayList<>();

        SimpleItemContainer box = new SimpleItemContainer((short) 8);
        box.addItemStack(new ItemStack(AetherhavenConstants.ITEM_GEODE, 2));
        GeodeCrack.ContainerBag bag = new GeodeCrack.ContainerBag(box, AetherhavenConstants.ITEM_GEODE, dropped::add);
        GeodeCrack session = new GeodeCrack(0);
        require(session.crack(bag, free, roll, 3) == GeodeCrack.Outcome.CHOOSE, "three pockets were not offered");
        require(rolls[0] == 3 && session.insides().size() == 3, "three pockets need three rolls, got " + rolls[0]);
        List<ItemStack> first = session.insides();
        require(session.crack(bag, free, roll, 3) == GeodeCrack.Outcome.CHOOSE && rolls[0] == 3 && session.insides().equals(first),
            "cracking again while choosing rerolled the pockets");
        require(geodes(box) == 1, "one geode should be used, " + geodes(box) + " left");
        require(session.closeUnpicked() == 0, "closing should keep the first pocket");
        require(count(box, first.get(0)) >= first.get(0).getQuantity() && dropped.isEmpty(), "the first pocket is not in the bag");

        SimpleItemContainer full = new SimpleItemContainer((short) 1);
        full.addItemStack(new ItemStack(AetherhavenConstants.ITEM_GEODE, 2));
        GeodeCrack refused = new GeodeCrack(0);
        GeodeCrack.Outcome outcome = refused.crack(new GeodeCrack.ContainerBag(full, AetherhavenConstants.ITEM_GEODE, dropped::add), free, roll, 3);
        require(outcome == GeodeCrack.Outcome.NO_ROOM && geodes(full) == 2, "a full bag lost a geode (" + outcome + ")");
        return "3 rolls, no reroll, first pocket kept on close, full bag refused with both geodes kept";
    }

    private static int geodes(SimpleItemContainer box) {
        return box.countItemStacks(s -> AetherhavenConstants.ITEM_GEODE.equals(s.getItemId()));
    }

    private static int count(SimpleItemContainer box, ItemStack like) {
        return box.countItemStacks(s -> like.getItemId().equals(s.getItemId()));
    }

    private static void require(boolean ok, String message) {
        if (!ok) {
            throw new IllegalStateException(message);
        }
    }
}
