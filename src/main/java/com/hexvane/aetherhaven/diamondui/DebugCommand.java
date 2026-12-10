package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

final class DebugCommand extends AbstractCommandCollection {
   DebugCommand() {
      super("debug", "Screen debug for you: on, off or status (says what Aetherfolk did with every screen and HUD that opens).");
      this.requireNoPermission();
      this.addSubCommand(new Sub("on"));
      this.addSubCommand(new Sub("off"));
      this.addSubCommand(new Sub("status"));
   }

   private static final class Sub extends AbstractPlayerCommand {
      private final String state;

      Sub(String var1) {
         super(var1, "Screen debug for you: " + var1);
         this.requireNoPermission();
         this.state = var1;
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         switch (this.state) {
            case "on":
               UiDebug.set(var4.getUuid(), true);
               var1.sendMessage(Message.raw("[Aetherfolk] Debug is on for you. Every screen and HUD that opens now says here (and in the server log) what Aetherfolk did with it. Try /af ui all."));
               break;
            case "off":
               UiDebug.set(var4.getUuid(), false);
               var1.sendMessage(Message.raw("[Aetherfolk] Debug is off for you."));
               break;
            default:
               var1.sendMessage(Message.raw("[Aetherfolk] Debug is " + (UiDebug.on(var4) ? "on" : "off") + " for you. Use /af debug on or /af debug off."));
         }

      }
   }
}
