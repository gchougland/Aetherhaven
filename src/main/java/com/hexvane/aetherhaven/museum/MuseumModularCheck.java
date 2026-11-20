package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /ah test museumplan} (DESIGN 4.5 rule 9, 7.4 gate 4): the generated plan read back against the prefabs and the world. m2-plan also adds {@code /ah test museumspine} (proof P1, {@code arms}) from {@link #register}.
 * OWNER: m2-plan. Empty in B0: the command exists and answers that it is not built, so a script that waits for
 * "Museum plan check: PASS" cannot pass by accident.
 */
public final class MuseumModularCheck extends AbstractAsyncCommand {
    /** Every line this command prints starts with this, then PASS or FAIL. */
    public static final String LINE = "Museum plan check: ";

    public MuseumModularCheck() {
        super("museumplan", "Walk-in Museum: print the generated plan, the first six wrong slots, refusals and the entity budget");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. m2-plan: add this role's other test commands here too. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumModularCheck());
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String text = LINE + "FAIL at seam: m2-plan has not built this yet";
        ctx.sendMessage(Message.raw(text));
        HytaleLogger.forEnclosingClass().atInfo().log(text);
        return CompletableFuture.completedFuture(null);
    }
}
