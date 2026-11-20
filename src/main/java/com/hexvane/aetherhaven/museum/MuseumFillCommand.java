package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /ah test museumfill} (DESIGN 7.5): fills a fixture town's museum completely and prints the entity counts, so a person can read the frame rate in the real client.
 * OWNER: m2-life. Empty in B0: the command exists and answers that it is not built, so a script that waits for
 * "Museum fill: PASS" cannot pass by accident.
 */
public final class MuseumFillCommand extends AbstractAsyncCommand {
    /** Every line this command prints starts with this, then PASS or FAIL. */
    public static final String LINE = "Museum fill: ";

    public MuseumFillCommand() {
        super("museumfill", "Walk-in Museum: fill a fixture town's museum completely and print the entity counts");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. m2-life: add this role's other test commands here too. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumFillCommand());
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String text = LINE + "FAIL at seam: m2-life has not built this yet";
        ctx.sendMessage(Message.raw(text));
        HytaleLogger.forEnclosingClass().atInfo().log(text);
        return CompletableFuture.completedFuture(null);
    }
}
