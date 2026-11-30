package dev.diamondui;

import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;

final class DuiCommand extends AbstractCommandCollection {
    DuiCommand() {
        super("dui", "Diamond UI camera and screen test commands");
        requireNoPermission();
        addAliases("diamondui");
        addSubCommand(new ViewCommand());
        addSubCommand(new UiCommand());
    }
}
