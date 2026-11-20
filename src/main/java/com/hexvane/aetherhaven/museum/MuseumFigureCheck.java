package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /ah test museumfigure}: one figure per dais after sleep, wake and restart, armour read back piece by piece. m2-figures also adds the person's look-at command {@code /ah test figure} (proof P3) from {@link #register}.
 * OWNER: m2-figures. Empty in B0: the command exists and answers that it is not built, so a script that waits for
 * "Museum figure check: PASS" cannot pass by accident.
 */
public final class MuseumFigureCheck extends AbstractAsyncCommand {
    /** Every line this command prints starts with this, then PASS or FAIL. */
    public static final String LINE = "Museum figure check: ";

    public MuseumFigureCheck() {
        super("museumfigure", "Walk-in Museum: armour figures counted, read back and respawned (proofs P6, P8, P10)");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. m2-figures: add this role's other test commands here too. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumFigureCheck());
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String text = LINE + "FAIL at seam: m2-figures has not built this yet";
        ctx.sendMessage(Message.raw(text));
        HytaleLogger.forEnclosingClass().atInfo().log(text);
        return CompletableFuture.completedFuture(null);
    }
}
