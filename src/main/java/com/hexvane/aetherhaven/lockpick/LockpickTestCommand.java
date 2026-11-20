package com.hexvane.aetherhaven.lockpick;

import com.hexvane.aetherhaven.ui.ToolKeyPrompts;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/** {@code /ah test lockpick}: the tables load, every item is real, and sensible play opens 200 seeded locks per tier. */
public final class LockpickTestCommand extends AbstractAsyncCommand {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int LOCKS_PER_TIER = 200;
    private static final String STRONGBOX_ROOT = "Aetherhaven_Strongbox_Secondary_Root";

    public LockpickTestCommand() {
        super("lockpick", "Check strongbox tiers, loot items and that every seeded lock can be opened");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Nonnull
    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String failure = null;
        int tiers = 0;
        int locks = 0;
        int worstBroken = 0;
        Set<String> lootItems = new LinkedHashSet<>();
        try {
            LockpickCatalog catalog = LockpickCatalog.get();
            tiers = catalog.tiers().size();
            if (tiers < 3) {
                failure = "tables: " + tiers + " strongbox tiers loaded, expected 3";
            } else if (!LockpickService.itemExists(LockpickCatalog.LOCKPICK_ITEM)) {
                failure = "items: " + LockpickCatalog.LOCKPICK_ITEM + " does not exist";
            } else if (!LockpickService.itemExists(LockpickCatalog.GOLD_ITEM)) {
                failure = "items: " + LockpickCatalog.GOLD_ITEM + " does not exist";
            }
            for (StrongboxTier tier : catalog.tiers()) {
                if (failure != null) {
                    break;
                }
                Item box = Item.getAssetMap().getAsset(tier.itemId());
                if (box == null) {
                    failure = "items: " + tier.itemId() + " does not exist";
                    break;
                }
                // The box must open its lock from the secondary input, with a key prompt, instead of being placed.
                String rootId = box.getInteractions().get(InteractionType.Secondary);
                RootInteraction root = rootId == null ? null : RootInteraction.getAssetMap().getAsset(rootId);
                if (!STRONGBOX_ROOT.equals(rootId) || root == null) {
                    failure = "interaction: " + tier.itemId() + " binds Secondary to " + rootId + ", expected " + STRONGBOX_ROOT;
                    break;
                }
                if (!ToolKeyPrompts.isPromptKey(root.getHudInputBindingEntry())) {
                    failure = "interaction: " + STRONGBOX_ROOT + " has no key prompt";
                    break;
                }
                StrongboxTier.Loot loot = tier.loot();
                if (loot.goldMin() % 5 != 0 || loot.goldMax() % 5 != 0 || loot.cleanGold() % 5 != 0) {
                    failure = "loot: " + tier.id() + " gold is not in fives";
                    break;
                }
                if (loot.entries().isEmpty()) {
                    failure = "loot: " + tier.id() + " has no loot";
                    break;
                }
                for (StrongboxTier.Entry entry : loot.entries()) {
                    lootItems.add(entry.itemId());
                }
                for (StrongboxTier.Entry entry : loot.cleanBonus()) {
                    lootItems.add(entry.itemId());
                }
                for (long seed = 0; seed < LOCKS_PER_TIER && failure == null; seed++) {
                    LockSolver.Result result = LockSolver.solve(tier.newPuzzle(1, seed));
                    locks++;
                    worstBroken = Math.max(worstBroken, result.brokenPicks());
                    if (!result.opened() || result.brokenPicks() >= tier.pickBudget()) {
                        failure = "solver: " + tier.id() + " seed " + seed + " opened=" + result.opened()
                            + " broken=" + result.brokenPicks() + " budget=" + tier.pickBudget();
                    }
                }
            }
            if (failure == null) {
                for (String itemId : lootItems) {
                    if (!LockpickService.itemExists(itemId)) {
                        failure = "loot: item " + itemId + " does not exist";
                        break;
                    }
                }
            }
        } catch (RuntimeException error) {
            failure = "run: " + error;
        }
        String text = failure == null
            ? "Lockpicking check: PASS. " + tiers + " strongbox tiers, " + lootItems.size() + " loot items all real, "
                + locks + " seeded locks opened by the solver, at most " + worstBroken + " picks broken."
            : "Lockpicking check: FAIL at " + failure;
        ctx.sendMessage(Message.raw(text));
        LOGGER.atInfo().log(text);
        return CompletableFuture.completedFuture(null);
    }
}
