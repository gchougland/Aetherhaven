package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /ah test museumhabitat}: every fish and critter exactly one inside its volume, water, leash points, the cap.
 * OWNER: m2-habitats. Empty in B0: the command exists and answers that it is not built, so a script that waits for
 * "Museum habitat check: PASS" cannot pass by accident.
 */
public final class MuseumHabitatCheck extends AbstractAsyncCommand {
    /** Every line this command prints starts with this, then PASS or FAIL. */
    public static final String LINE = "Museum habitat check: ";

    public MuseumHabitatCheck() {
        super("museumhabitat", "Walk-in Museum: every resident exactly once inside its habitat (proofs P2, P5, P7, P13)");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. m2-habitats: add this role's other test commands here too. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumHabitatCheck());
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String text = LINE + "FAIL at seam: m2-habitats has not built this yet";
        ctx.sendMessage(Message.raw(text));
        HytaleLogger.forEnclosingClass().atInfo().log(text);
        return CompletableFuture.completedFuture(null);
    }
}
