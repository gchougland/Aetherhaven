package com.hexvane.aetherhaven.noticeboard;

import com.google.gson.Gson;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/** {@code /ah test noticeboard}: read-only checks of the Notice Board's data, rules and saved state. */
final class NoticeBoardCheckCommand extends AbstractAsyncCommand {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    NoticeBoardCheckCommand() {
        super("noticeboard", "Check the Town Notice Board's block, requests and rules");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String stage = "block";
        try {
            if (Item.getAssetMap().getAsset(NoticeBoardBootstrap.BLOCK_ID) == null) {
                return fail(ctx, stage, NoticeBoardBootstrap.BLOCK_ID + " is not a loaded item");
            }
            stage = "requests";
            NoticeBoardCatalog catalog = NoticeBoardCatalog.get();
            if (catalog.optionsFor("unknown_kind").isEmpty()) {
                return fail(ctx, stage, "no default requests were loaded");
            }
            int options = 0;
            for (var entry : catalog.all().entrySet()) {
                for (NoticeBoardRules.Option o : entry.getValue()) {
                    options++;
                    if (Item.getAssetMap().getAsset(o.itemId()) == null) {
                        return fail(ctx, stage, entry.getKey() + " asks for missing item " + o.itemId());
                    }
                }
            }
            stage = "pick";
            UUID town = UUID.fromString("00000000-0000-0000-0000-00000000ab01");
            List<NoticeBoardRules.Resident> residents = List.of(
                new NoticeBoardRules.Resident("Aetherhaven_Farmer", "farmer"),
                new NoticeBoardRules.Resident("Aetherhaven_Chef", "chef"),
                new NoticeBoardRules.Resident("Aetherhaven_Miner", "miner"),
                new NoticeBoardRules.Resident("Aetherhaven_Logger", "logger"));
            var first = NoticeBoardRules.pick(residents, catalog::optionsFor, -719000L, town);
            var again = NoticeBoardRules.pick(residents, catalog::optionsFor, -719000L, town);
            if (first.size() != NoticeBoardRules.REQUESTS_PER_DAY) {
                return fail(ctx, stage, "expected three requests, got " + first.size());
            }
            for (int i = 0; i < first.size(); i++) {
                if (!first.get(i).getItemId().equals(again.get(i).getItemId())
                    || !first.get(i).getVillagerRoleId().equals(again.get(i).getVillagerRoleId())) {
                    return fail(ctx, stage, "the same day and town gave different requests");
                }
            }
            stage = "state";
            TownNoticeBoard board = new TownNoticeBoard();
            board.post(-719000L, first);
            NoticeBoardRules.fulfil(board, 0, "check");
            TownNoticeBoard back = new Gson().fromJson(new Gson().toJson(board), TownNoticeBoard.class);
            if (back.getDay() == null || back.getDay() != -719000L || !back.getRequests().get(0).isDone()) {
                return fail(ctx, stage, "the board did not survive a save and load");
            }
            report(ctx, "Notice Board check: PASS. " + catalog.all().size() + " villager kinds, " + options
                + " request options, every item real, picks stable, state round trip ok.");
            return CompletableFuture.completedFuture(null);
        } catch (RuntimeException e) {
            return fail(ctx, stage, String.valueOf(e.getMessage()));
        }
    }

    private static CompletableFuture<Void> fail(CommandContext ctx, String stage, String cause) {
        report(ctx, "Notice Board check: FAIL at " + stage + ": " + cause);
        return CompletableFuture.completedFuture(null);
    }

    private static void report(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw(text));
        LOG.atInfo().log(text);
    }
}
