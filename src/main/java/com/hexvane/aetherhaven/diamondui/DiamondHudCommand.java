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

final class DiamondHudCommand extends AbstractCommandCollection {
   DiamondHudCommand() {
      super("hud", "The diamond HUD (our conversation screen, info panel, shop and quest board looks) for you: on, off or status.");
      this.requireNoPermission();
      this.addSubCommand(new Sub("on"));
      this.addSubCommand(new Sub("off"));
      this.addSubCommand(new Sub("status"));
   }

   private static void run(String var0, CommandContext var1, PlayerRef var2) {
      if (Switches.builtIn()) {
         var1.sendMessage(Message.raw("[Aetherfolk] The diamond HUD is part of Aetherhaven itself now: use /ah diamondhud on or /ah diamondhud off. (This mod keeps the lively NPCs, /af npcs.)"));
      } else {
         switch (var0) {
            case "on":
            case "true":
               Switches.setDiamond(var2.getUuid(), true);
               InfoHud.refresh(var2);
               var1.sendMessage(Message.raw("[Aetherfolk] Diamond HUD is on for you: our conversation screen, info panel, shop and quest board looks. Open screens change the next time they open."));
               break;
            case "off":
            case "false":
               Switches.setDiamond(var2.getUuid(), false);
               InfoHud.refresh(var2);
               var1.sendMessage(Message.raw("[Aetherfolk] Diamond HUD is off for you: Aetherhaven's own screens. Open screens change the next time they open (leave and rejoin if the corner panel looks mixed)."));
               break;
            default:
               var1.sendMessage(Message.raw("[Aetherfolk] The diamond HUD is " + (Switches.diamond(var2.getUuid()) ? "on" : "off") + " for you. Use /af hud on or /af hud off."));
         }

      }
   }

   private static final class Sub extends AbstractPlayerCommand {
      private final String state;

      Sub(String var1) {
         super(var1, "The diamond HUD for you: " + var1);
         this.requireNoPermission();
         this.state = var1;
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         DiamondHudCommand.run(this.state, var1, var4);
      }
   }
}
