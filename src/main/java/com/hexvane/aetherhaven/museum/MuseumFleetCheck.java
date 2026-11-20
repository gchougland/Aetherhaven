package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /ah test museumfleet}: many towns' interiors kept on disk; nothing happens for a town until its Door is used.
 * OWNER: m2-life. Empty in B0: the command exists and answers that it is not built, so a script that waits for
 * "Museum fleet check: PASS" cannot pass by accident.
 */
public final class MuseumFleetCheck extends AbstractAsyncCommand {
    /** Every line this command prints starts with this, then PASS or FAIL. */
    public static final String LINE = "Museum fleet check: ";

    public MuseumFleetCheck() {
        super("museumfleet", "Walk-in Museum: fifty kept interiors at boot (proof P11)");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. m2-life: add this role's other test commands here too. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumFleetCheck());
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String text = LINE + "FAIL at seam: m2-life has not built this yet";
        ctx.sendMessage(Message.raw(text));
        HytaleLogger.forEnclosingClass().atInfo().log(text);
        return CompletableFuture.completedFuture(null);
    }
}
