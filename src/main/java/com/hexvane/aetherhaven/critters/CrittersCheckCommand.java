package com.hexvane.aetherhaven.critters;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/** /ah test critters: every listed creature role and every critter item exists on this server. Read-only. */
final class CrittersCheckCommand extends AbstractAsyncCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    CrittersCheckCommand() {
        super("critters", "Check the Critter Net data: every listed creature and critter item exists");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Nonnull
    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String result;
        try {
            result = run();
        } catch (RuntimeException e) {
            result = "Critters check: FAIL at run: " + e;
        }
        ctx.sendMessage(Message.raw(result));
        LOG.atInfo().log(result);
        return CompletableFuture.completedFuture(null);
    }

    @Nonnull
    private static String run() {
        List<CritterCatalog.Entry> all = CritterCatalog.get().all();
        if (all.isEmpty()) {
            return "Critters check: FAIL at catalog: no critters loaded";
        }
        if (Item.getAssetMap().getAsset(CritterNetInteraction.NET_ITEM_ID) == null) {
            return "Critters check: FAIL at items: " + CritterNetInteraction.NET_ITEM_ID + " is missing";
        }
        List<String> missingRoles = new ArrayList<>();
        List<String> missingItems = new ArrayList<>();
        for (CritterCatalog.Entry entry : all) {
            if (NPCPlugin.get().getIndex(entry.roleId()) < 0) {
                missingRoles.add(entry.roleId());
            }
            if (Item.getAssetMap().getAsset(entry.itemId()) == null) {
                missingItems.add(entry.itemId());
            }
        }
        if (!missingRoles.isEmpty()) {
            return "Critters check: FAIL at roles: missing " + String.join(", ", missingRoles);
        }
        if (!missingItems.isEmpty()) {
            return "Critters check: FAIL at items: missing " + String.join(", ", missingItems);
        }
        return "Critters check: PASS. " + all.size() + " critters, every creature role and item exists, plus the net.";
    }
}
