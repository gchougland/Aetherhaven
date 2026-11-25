package com.hexvane.aetherhaven.post;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import javax.annotation.Nonnull;

/**
 * Player mail's setup (design B), called once from the mail feature's setup, after the post foundations started: the
 * letter store and {@link PostService}, the mailbox owner component with its flag and parcel switcher, and the kill-proof
 * test command. The Mailbox page itself stays in {@code mail/}.
 */
public final class PlayerMailBootstrap {
    private PlayerMailBootstrap() {}

    public static void register(@Nonnull AetherhavenPlugin core) {
        PostService.start(core.getDataDirectory());
        MailboxFlags.register(core, PostDesk::enabled);
        AetherhavenTestCommand.addFeatureCheck(new PostKillCommand());
    }
}
