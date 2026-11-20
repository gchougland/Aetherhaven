package com.hexvane.aetherhaven.charterring;

import com.hexvane.aetherhaven.ui.ToolKeyPrompts;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/** {@code /ah test charterring}: read-only check that the ring, its tuning, prompt and effects are all loaded. */
final class CharterRingCheckCommand extends AbstractAsyncCommand {
    CharterRingCheckCommand() {
        super("charterring", "Check the Charter Ring item, tuning, key prompt and effects");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Nonnull
    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String stage = "tuning";
        try {
            CharterRingTuning tuning = CharterRingTuning.get();
            if (!CharterRingTuning.loadedFromFile()) {
                throw new IllegalStateException(CharterRingTuning.FILE + " was not read; defaults in use");
            }
            stage = "item";
            Item item = Item.getAssetMap().getAsset(tuning.itemId());
            if (item == null) {
                throw new IllegalStateException("item " + tuning.itemId() + " is not loaded");
            }
            stage = "key prompt";
            String rootId = item.getInteractions().get(InteractionType.Secondary);
            RootInteraction root = rootId == null ? null : RootInteraction.getAssetMap().getAsset(rootId);
            String expected = ToolKeyPrompts.CHARTER_RING.promptKey(InteractionType.Secondary);
            if (root == null || !expected.equals(root.getHudInputBindingEntry())) {
                throw new IllegalStateException("secondary input has no " + expected + " prompt");
            }
            if (ToolKeyPrompts.items().get(tuning.itemId()) != ToolKeyPrompts.CHARTER_RING) {
                throw new IllegalStateException("the ring is not in the tool key list, so no key is shown");
            }
            stage = "sounds";
            for (String sound : new String[] {tuning.departureSound(), tuning.arrivalSound()}) {
                if (SoundEvent.getAssetMap().getIndex(sound) < 0) {
                    throw new IllegalStateException("sound " + sound + " is not loaded");
                }
            }
            stage = "rules";
            if (CharterRingPolicy.standCandidates(tuning.standSearchRadius()).isEmpty()) {
                throw new IllegalStateException("no landing columns");
            }
            if (CharterRingPolicy.decide(0, 1000L, null, false, false, false, true, false, tuning).allowed()) {
                throw new IllegalStateException("cooldown not enforced");
            }
            report(ctx, "Charter Ring check: PASS. Item, tuning (cooldown " + tuning.cooldownSeconds() + "s, wind-up "
                + tuning.windUpSeconds() + "s, damage lockout " + tuning.damageLockoutSeconds()
                + "s), key prompt and sounds are loaded.");
        } catch (RuntimeException ex) {
            report(ctx, "Charter Ring check: FAIL at " + stage + ": " + ex.getMessage());
        }
        return CompletableFuture.completedFuture(null);
    }

    private static void report(@Nonnull CommandContext ctx, @Nonnull String text) {
        ctx.sendMessage(Message.raw(text));
        HytaleLogger.forEnclosingClass().atInfo().log(text);
    }
}
