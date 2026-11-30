package com.hexvane.aetherhaven.command;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;

/** Core {@code /aetherhaven} tree; feature subplugins attach subcommands via {@link com.hexvane.aetherhaven.AetherhavenPlugin#registerAetherhavenSubcommand}. */
public final class AetherhavenCommand extends AbstractCommandCollection {
    public AetherhavenCommand() {
        super("aetherhaven", "aetherhaven_commands_root.commands.aetherhaven.root.desc");
        this.setPermissionGroups("hytale:Adventurer");
        this.addAliases("ah");
        this.addSubCommand(new AetherhavenUiCommand());
        this.addSubCommand(new AetherhavenStarterKitCommand());
        this.addSubCommand(new AetherhavenStarterTownCommand());
        this.addSubCommand(new AetherhavenTownsCommand());
        this.addSubCommand(new AetherhavenReplaceCharterCommand());
        this.addSubCommand(new AetherhavenTownCommand());
        this.addSubCommand(new AetherhavenReloadCommand());
        this.addSubCommand(new AetherhavenTransferCommand());
        this.addSubCommand(new ExportAvatarSkinCommand());
        this.addSubCommand(new CreateTownsfolkCommand());
        this.addSubCommand(new AetherhavenPlotsCommand());
        this.addSubCommand(new AetherhavenPlotTokenCommand());
        this.testCommand = new AetherhavenTestCommand();
        this.addSubCommand(new AetherhavenHalloweenCommand());
    }

    /** Held back from the tree until the feature packs have added their checks: an attached command takes no more. */
    private final AetherhavenTestCommand testCommand;
    private boolean testCommandAttached;

    /** Attaches /ah test. Call once, after every feature pack has registered. */
    public void attachTestCommand() {
        if (!this.testCommandAttached) {
            this.testCommandAttached = true;
            this.addSubCommand(this.testCommand);
        }
    }
}
