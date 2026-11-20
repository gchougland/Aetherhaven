package com.hexvane.aetherhaven.trophies;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/**
 * {@code /ah test trophies}: all eight trophies are registered, placeable items, and a made-up town state walks
 * through attending a festival, its end, the award, a full pack and the hand-over. Changes nothing in the world.
 */
public final class TrophiesCheckCommand extends AbstractAsyncCommand {
    static final int EXPECTED_TROPHIES = 8;
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public TrophiesCheckCommand() {
        super("trophies", "Check the Festival Trophies items and award rules");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        try {
            report(ctx, "Trophies check: PASS. " + run());
        } catch (CheckFailed failed) {
            report(ctx, "Trophies check: FAIL at " + failed.stage + ": " + failed.getMessage());
        } catch (RuntimeException e) {
            report(ctx, "Trophies check: FAIL at run: " + e);
        }
        return CompletableFuture.completedFuture(null);
    }

    @Nonnull
    private static String run() {
        List<String> festivals = TrophyRules.festivalIds();
        require(festivals.size() == EXPECTED_TROPHIES, "catalog",
            "expected " + EXPECTED_TROPHIES + " festivals with a trophy, found " + festivals.size());
        List<String> missing = new ArrayList<>();
        for (String itemId : TrophyRules.trophyItemIds()) {
            if (!TrophyService.itemExists(itemId) || BlockType.getAssetMap().getIndex(itemId) < 0) {
                missing.add(itemId);
            }
        }
        require(missing.isEmpty(), "items", "not registered as placeable items: " + String.join(", ", missing));

        int awards = 0;
        for (String festival : festivals) {
            awards += walk(festival);
        }
        return festivals.size() + " trophies registered and placeable, fixture walk gave " + awards
            + " awards (one per festival), none twice in a year, none to an absent member, a full pack kept its trophy waiting.";
    }

    /** A labelled fixture in memory: two members, one attends, the festival ends. Returns the awards handed over. */
    private static int walk(@Nonnull String festival) {
        String came = "fixture-attended";
        String stayedHome = "fixture-absent";
        String itemId = TrophyRules.trophyItemId(festival);
        require(itemId != null, "walk", festival + " has no trophy");
        TownTrophies state = new TownTrophies();
        long year = 3L;

        TrophyRules.observe(state, festival, year, List.of(came), id -> true);
        require(state.getAttendees().equals(List.of(came)), "attend", festival + ": attendance is " + state.getAttendees());

        TrophyRules.Outcome end = TrophyRules.observe(state, null, year, List.of(), id -> true);
        require(end.awarded().size() == 1 && itemId.equals(end.awarded().get(0).getItemId()), "end",
            festival + ": expected one " + itemId + ", got " + end.awarded().size() + " awards");
        require(!state.hasWaiting(stayedHome), "end", festival + ": a member who never came was given a trophy");

        require(TrophyRules.handOver(state, came, w -> false).isEmpty() && state.hasWaiting(came), "award",
            festival + ": a trophy that did not fit was lost");
        int given = TrophyRules.handOver(state, came, w -> true).size();
        require(given == 1 && !state.hasWaiting(came), "award", festival + ": hand-over gave " + given);

        TrophyRules.observe(state, festival, year, List.of(came), id -> true);
        TrophyRules.Outcome again = TrophyRules.observe(state, null, year, List.of(), id -> true);
        require(again.awarded().isEmpty(), "once a year", festival + ": awarded twice in one year");

        TrophyRules.observe(state, festival, year + 1, List.of(came), id -> true);
        TrophyRules.Outcome nextYear = TrophyRules.observe(state, null, year + 1, List.of(), id -> true);
        require(nextYear.awarded().size() == 1, "next year", festival + ": no trophy the year after");
        return given;
    }

    private static void require(boolean ok, @Nonnull String stage, @Nonnull String cause) {
        if (!ok) {
            throw new CheckFailed(stage, cause);
        }
    }

    private static void report(@Nonnull CommandContext ctx, @Nonnull String text) {
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log(text);
    }

    private static final class CheckFailed extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final String stage;

        CheckFailed(@Nonnull String stage, @Nonnull String cause) {
            super(cause);
            this.stage = stage;
        }
    }
}
