package com.hexvane.aetherhaven.archaeology;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/**
 * {@code /ah test archaeology}: the loot files load, every relic and tool is a registered item, and a seeded run of
 * 300 digs gives every tier and keeps the promise of a relic at least every sixth dig. Changes nothing.
 */
public final class ArchaeologyCheckCommand extends AbstractAsyncCommand {
    static final int EXPECTED_RELICS = 12;
    static final int DIGS = 300;
    static final long SEED = 20261119L;
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public ArchaeologyCheckCommand() {
        super("archaeology", "Check the Archaeology loot, relics and dig rules");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        try {
            report(ctx, "Archaeology check: PASS. " + run());
        } catch (CheckFailed failed) {
            report(ctx, "Archaeology check: FAIL at " + failed.stage + ": " + failed.getMessage());
        } catch (RuntimeException e) {
            report(ctx, "Archaeology check: FAIL at run: " + e);
        }
        return CompletableFuture.completedFuture(null);
    }

    @Nonnull
    private static String run() {
        ArchaeologyCatalog catalog = ArchaeologyCatalog.get();
        List<String> relics = catalog.relicItemIds();
        require(!catalog.tiers().isEmpty(), "catalog", "no loot tiers were loaded from " + ArchaeologyCatalog.PATH);
        require(relics.size() == EXPECTED_RELICS, "catalog", "expected " + EXPECTED_RELICS + " relics, found " + relics.size());
        require(catalog.pityDigs() == ArchaeologyLootPolicy.DEFAULT_PITY_DIGS, "catalog", "pity is " + catalog.pityDigs());

        List<String> missing = new ArrayList<>();
        for (String relic : relics) {
            if (!DigSpotService.itemExists(relic)) {
                missing.add(relic);
            }
        }
        for (String id : List.of(DigSpotService.TROWEL_ITEM, DigSpotService.DIG_SPOT_BLOCK)) {
            if (!DigSpotService.itemExists(id)) {
                missing.add(id);
            }
        }
        require(missing.isEmpty(), "items", "not registered: " + String.join(", ", missing));
        require(BlockType.getAssetMap().getIndex(DigSpotService.DIG_SPOT_BLOCK) >= 0, "items", "the dig spot has no block");

        int skipped = catalog.reportUnknownOnce(DigSpotService::itemExists);
        ArchaeologyLootPolicy.Spread spread = ArchaeologyLootPolicy.simulate(
            catalog.tiers(), new Random(SEED), DIGS, catalog.pityDigs(), DigSpotService::itemExists);
        require(spread.digs() == DIGS, "digs", "only " + spread.digs() + " of " + DIGS + " digs gave anything");
        require(spread.byTier().size() == catalog.tiers().size(), "digs", "a tier never dropped: " + spread.byTier());
        require(spread.longestWait() <= catalog.pityDigs(), "digs",
            "a relic took " + spread.longestWait() + " digs, the promise is " + catalog.pityDigs());
        require(spread.relics().size() >= EXPECTED_RELICS / 2, "digs",
            "only " + spread.relics().size() + " different relics in " + DIGS + " digs");
        return catalog.tiers().size() + " tiers, " + relics.size() + " relics registered, " + DIGS + " seeded digs gave "
            + spread.byTier() + " with " + spread.relics().size() + " different relics, longest wait for a relic "
            + spread.longestWait() + " digs, " + skipped + " optional finds skipped as unknown items.";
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
