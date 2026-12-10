package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;

final class ImmersiveNpcsCommand extends AbstractCommandCollection {
   ImmersiveNpcsCommand() {
      super("npcs", "The immersive NPCs (walking and routes, glances, waves, gestures, emotes, chats, reactions, running and hiding) for the whole server: on, off or status.");
      this.addSubCommand(new Sub("on"));
      this.addSubCommand(new Sub("off"));
      this.addSubCommand(new Sub("status"));
   }

   private static void run(String var0, CommandContext var1) {
      switch (var0) {
         case "on":
         case "true":
            Switches.setNpcs(true);
            var1.sendMessage(Message.raw("[Aetherfolk] Immersive NPCs are on for the whole server (saved in the settings file)."));
            break;
         case "off":
         case "false":
            Switches.setNpcs(false);
            var1.sendMessage(Message.raw("[Aetherfolk] Immersive NPCs are off for the whole server: the game's own NPCs (saved in the settings file). Villagers in the middle of a chat or hiding are let go within a moment."));
            break;
         default:
            var1.sendMessage(Message.raw("[Aetherfolk] Immersive NPCs are " + (Switches.npcs() ? "on" : "off") + " for the whole server. Use /af npcs on or /af npcs off."));
      }

   }

   private static final class Sub extends CommandBase {
      private final String state;

      Sub(String var1) {
         super(var1, "Immersive NPCs for the whole server: " + var1);
         this.state = var1;
      }

      protected void executeSync(CommandContext var1) {
         ImmersiveNpcsCommand.run(this.state, var1);
      }
   }
}
