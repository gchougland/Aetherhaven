package com.hexvane.aetherhaven.museum;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/**
 * {@code /ah test museum}: reads the wings this server loaded and runs the donation rules on a scratch record. It
 * changes no town and gives no items.
 */
public final class MuseumCheckCommand extends AbstractAsyncCommand {
    /** The wings this feature ships. Wings from other features are counted but not required. */
    static final List<String> OWN_WINGS = List.of("minerals", "flora", "bestiary", "treasures");

    public MuseumCheckCommand() {
        super("museum", "Check the Museum's wings, exhibits, rewards and donation rules");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String text;
        try {
            text = "Museum check: PASS. " + run();
        } catch (IllegalStateException failed) {
            text = "Museum check: FAIL at " + failed.getMessage();
        } catch (RuntimeException broken) {
            text = "Museum check: FAIL at run: " + broken;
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
        require(MuseumService.available(), "feature", "the Museum pack is not loaded");
        MuseumCatalog catalog = MuseumCatalog.current();
        int rewards = 0;
        for (String id : OWN_WINGS) {
            MuseumWing wing = catalog.wing(id);
            require(wing != null, "catalog", "wing " + id + " did not load");
            require(wing.exhibits().size() >= 10, "catalog", "wing " + id + " shows only " + wing.exhibits().size() + " exhibits");
            require(Item.getAssetMap().getAsset(wing.iconItemId()) != null, "catalog", "wing " + id + " icon " + wing.iconItemId() + " is not an item");
            for (MuseumWing.Reward reward : wing.rewards()) {
                require(reward.goldCoins() % 5 == 0, "rewards", id + " step " + reward.atCount() + " gold is not a multiple of five");
                for (MuseumWing.RewardItem item : reward.items()) {
                    require(Item.getAssetMap().getAsset(item.itemId()) != null, "rewards", id + " gives " + item.itemId() + ", which is not an item");
                }
                rewards++;
            }
        }
        for (String skipped : catalog.skipped()) {
            require(!OWN_WINGS.contains(skipped.substring(0, skipped.indexOf(':'))), "catalog", "exhibit " + skipped + " is not an item");
        }
        require(Item.getAssetMap().getAsset(GoldCoinPayment.coinItemId()) != null, "rewards", "the gold coin item is missing");
        for (int index = 1; index < catalog.wings().size(); index++) {
            require(catalog.wings().get(index - 1).order() <= catalog.wings().get(index).order(), "catalog", "wings are not sorted by order");
        }

        // The rules, on a record nobody owns.
        MuseumWing wing = catalog.wings().getFirst();
        TownMuseum scratch = new TownMuseum();
        String first = wing.exhibits().getFirst().itemId();
        require(MuseumPolicy.check(scratch, wing, first, 0) == MuseumPolicy.Refusal.NOT_HELD, "rules", "an item not carried was accepted");
        require(MuseumPolicy.record(scratch, wing, first, "Check", null, -719162L), "rules", "a first donation was refused");
        require(MuseumPolicy.check(scratch, wing, first, 1) == MuseumPolicy.Refusal.ALREADY_SHOWN, "rules", "a duplicate was accepted");
        for (MuseumWing.Exhibit exhibit : wing.exhibits()) {
            MuseumPolicy.record(scratch, wing, exhibit.itemId(), "Check", null, -719162L);
        }
        require(MuseumPolicy.complete(scratch, wing), "rules", "a full wing does not count as complete");
        List<MuseumWing.Reward> due = MuseumPolicy.dueRewards(scratch, wing);
        require(due.size() == wing.rewards().size(), "rules", "a full wing owes " + due.size() + " of " + wing.rewards().size() + " reward steps");
        for (MuseumWing.Reward reward : due) {
            scratch.wing(wing.id()).markPaid(reward.atCount());
        }
        require(MuseumPolicy.dueRewards(scratch, wing).isEmpty(), "rules", "a paid reward step is owed again");
        Gson gson = new Gson();
        TownMuseum loaded = gson.fromJson(gson.toJson(scratch), TownMuseum.class);
        require(MuseumPolicy.donatedCount(loaded, wing) == wing.exhibits().size() && MuseumPolicy.dueRewards(loaded, wing).isEmpty(),
            "save", "a saved museum did not load back the same");
        require(MuseumPolicy.donatedCount(gson.fromJson("{}", TownMuseum.class), wing) == 0, "save", "an old save did not load as empty");

        return catalog.wings().size() + " wings, " + catalog.totalExhibits() + " exhibits, " + rewards + " reward steps in the Museum's own wings, "
            + catalog.skipped().size() + " exhibits from other features left out, donation rules and save round trip hold.";
    }

    /** {@code /ah test museumopen}: opens the Museum page for the caller's active town without the building. */
    public static final class Open extends AbstractPlayerCommand {
        public Open() {
            super("museumopen", "Open the Museum page for your active town without the Museum building");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext context,
            @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef,
            @Nonnull World world
        ) {
            MuseumService.open(ref, store, playerRef, false);
        }
    }
}
