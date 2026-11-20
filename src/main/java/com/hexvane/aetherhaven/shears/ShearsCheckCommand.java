package com.hexvane.aetherhaven.shears;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/** /ah test shears: every mapped leaf block and sapling item exists in the loaded asset maps. Read-only. */
final class ShearsCheckCommand extends AbstractAsyncCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    ShearsCheckCommand() {
        super("shears", "Check the Sapling Shears leaf and sapling ids against the loaded assets");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String line;
        try {
            line = run();
        } catch (Exception e) {
            line = "Sapling Shears check: FAIL at run: " + e;
        }
        ctx.sendMessage(Message.raw(line));
        LOG.atInfo().log(line);
        return CompletableFuture.completedFuture(null);
    }

    @Nonnull
    private static String run() {
        SaplingShearsRules rules = SaplingShearsCatalog.get();
        if (Item.getAssetMap().getAsset(rules.shearsItemId()) == null) {
            return "Sapling Shears check: FAIL at item: " + rules.shearsItemId() + " is not a loaded item";
        }
        if (rules.leaves().isEmpty()) {
            return "Sapling Shears check: FAIL at data: no leaf mappings loaded from " + SaplingShearsCatalog.PATH;
        }
        if (rules.dropChance() <= 0.0) {
            return "Sapling Shears check: FAIL at data: drop chance is " + rules.dropChance();
        }
        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : rules.leaves().entrySet()) {
            if (BlockType.getAssetMap().getAsset(e.getKey()) == null) {
                missing.add("block " + e.getKey());
            }
            for (String sapling : e.getValue()) {
                if (Item.getAssetMap().getAsset(sapling) == null) {
                    missing.add("item " + sapling);
                }
            }
        }
        if (!missing.isEmpty()) {
            return "Sapling Shears check: FAIL at ids: " + missing.size() + " missing (" + String.join(", ", missing) + ")";
        }
        String sound = rules.snipSoundEventId();
        if (sound != null && SoundEvent.getAssetMap().getIndex(sound) < 0) {
            return "Sapling Shears check: FAIL at sound: " + sound + " is not a loaded sound event";
        }
        return "Sapling Shears check: PASS. " + rules.leaves().size() + " leaf blocks give " + rules.allSaplings().size()
            + " saplings at " + Math.round(rules.dropChance() * 100) + " percent; " + rules.shearsItemId() + " loaded.";
    }
}
