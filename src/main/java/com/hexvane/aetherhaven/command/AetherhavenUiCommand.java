package com.hexvane.aetherhaven.command;

import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Locale;

final class AetherhavenUiCommand extends AbstractPlayerCommand {
    private final RequiredArg<String> choice = withRequiredArg("style", "classic, diamond or status", ArgTypes.STRING);

    AetherhavenUiCommand() {
        super("ui", "Choose your Aetherhaven UI style");
        requireNoPermission();
    }

    @Override
    protected void execute(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref,
                           PlayerRef player, World world) {
        var styles = PlayerUiStyle.available();
        switch (ctx.get(choice).toLowerCase(Locale.ROOT)) {
            case "status" -> { }
            case "classic" -> { if (styles != null) styles.setDiamond(player, false); }
            case "diamond" -> {
                if (styles == null) {
                    ctx.sendMessage(Message.raw("Diamond UI is unavailable on this server."));
                    return;
                }
                styles.setDiamond(player, true);
            }
            default -> {
                ctx.sendMessage(Message.raw("Use /ah ui classic, /ah ui diamond, or /ah ui status."));
                return;
            }
        }
        String active = styles != null && styles.usesDiamond(player) ? "Diamond" : "Classic";
        ctx.sendMessage(Message.raw("Your Aetherhaven UI style is " + active + "."));
    }
}
