package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;

final class DuiCommand extends AbstractCommandCollection {
   DuiCommand() {
      super("dui", "Diamond UI camera and screen test commands");
      this.requireNoPermission();
      this.addAliases(new String[]{"diamondui"});
      this.addSubCommand(new ViewCommand());
      this.addSubCommand(new UiCommand());
   }
}
