package com.hexvane.aetherhaven.lots;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.util.concurrent.CompletableFuture;

/** {@code /ah test lots}: walks one lot through its whole life on throwaway state. It reads and changes no town. */
public final class LotsTestCommand extends AbstractAsyncCommand {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public LotsTestCommand() {
        super("lots", "Walk a deeded lot through create, sell, access checks and rent lapse on throwaway state");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        String line = LotsSelfCheck.run();
        ctx.sendMessage(Message.raw(line));
        LOGGER.atInfo().log(line);
        return line.startsWith("Lots check: PASS. ")
            ? CompletableFuture.completedFuture(null)
            : CompletableFuture.failedFuture(new IllegalStateException(line));
    }
}
