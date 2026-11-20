package com.hexvane.aetherhaven.bridge;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/**
 * {@code /ah test bridge}: read-only. The plan for a 12 block span has the expected blocks, and every style names
 * blocks and items this game really has.
 */
final class BridgeTestCommand extends AbstractAsyncCommand {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    BridgeTestCommand() {
        super("bridge", "Check the Bridge Builder plan and the blocks of every bridge style");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String result;
        try {
            result = run();
        } catch (RuntimeException e) {
            result = "Bridge check: FAIL at run: " + e;
        }
        ctx.sendMessage(Message.raw(result));
        LOGGER.atInfo().log(result);
        return CompletableFuture.completedFuture(null);
    }

    @Nonnull
    private static String run() {
        // Ends 13 apart leave 12 open blocks; the ground lies four blocks under the banks.
        BridgePlan plan = BridgePlan.plan(0, 64, 0, 13, 64, 0, (x, y, z) -> y > 60);
        int deck = plan.count(BridgePlan.Part.DECK);
        int rail = plan.count(BridgePlan.Part.RAIL);
        int post = plan.count(BridgePlan.Part.POST);
        if (plan.length() != 12 || deck != 36 || rail != 24 || post != 8) {
            return "Bridge check: FAIL at plan: a 12 block span gave length " + plan.length() + ", deck " + deck
                + ", rail " + rail + ", post " + post + " (expected 12, 36, 24, 8)";
        }
        List<BridgeStyle> styles = BridgeStyleCatalog.get().all();
        if (styles.size() < 3) {
            return "Bridge check: FAIL at styles: " + styles.size() + " styles loaded, expected at least 3";
        }
        for (BridgeStyle style : styles) {
            List<String> missing = BridgeBuildService.missingBlocks(style);
            if (!missing.isEmpty()) {
                return "Bridge check: FAIL at blocks: style " + style.id() + " names unknown blocks " + missing;
            }
            for (BridgePlan.Part part : BridgePlan.Part.values()) {
                if (Item.getAssetMap().getAsset(style.blockId(part)) == null) {
                    return "Bridge check: FAIL at items: style " + style.id() + " charges unknown item " + style.blockId(part);
                }
            }
        }
        if (Item.getAssetMap().getAsset(BridgeBuilderInteraction.ITEM_ID) == null) {
            return "Bridge check: FAIL at item: " + BridgeBuilderInteraction.ITEM_ID + " is not loaded";
        }
        return "Bridge check: PASS. A 12 block span plans " + deck + " deck, " + rail + " railing and " + post
            + " post blocks; " + styles.size() + " styles, every block and item exists.";
    }
}
