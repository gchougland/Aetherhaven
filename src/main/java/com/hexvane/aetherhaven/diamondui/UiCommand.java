package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

final class UiCommand extends AbstractCommandCollection {
   UiCommand() {
      super("ui", "Test every restyled screen and HUD: list, open <name>, all (a new one every few seconds), stop, check.");
      this.requireNoPermission();
      this.addSubCommand(new Sub("list"));
      this.addSubCommand(new Open());
      this.addSubCommand(new Sub("all"));
      this.addSubCommand(new Sub("stop"));
      this.addSubCommand(new Sub("check"));
   }

   private static boolean diamondOn(CommandContext var0, PlayerRef var1) {
      if (!Switches.builtIn() && !Switches.diamond(var1)) {
         var0.sendMessage(Message.raw("[Aetherfolk] The diamond HUD is off for you, so the screens would show Aetherhaven's own look. /af hud on first."));
         return false;
      } else {
         return true;
      }
   }

   private static final class Sub extends AbstractPlayerCommand {
      private final String what;

      Sub(String var1) {
         super(var1, "Screen test: " + var1);
         this.requireNoPermission();
         this.what = var1;
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         switch (this.what) {
            case "list":
               var1.sendMessage(Message.raw("[Aetherfolk] Screens to test (/af ui open <name>, or /af ui all):"));

               for(UiTest.Screen var9 : UiTest.screens().values()) {
                  String var10001 = var9.name();
                  var1.sendMessage(Message.raw("  " + var10001 + " - " + var9.about()));
               }
               break;
            case "all":
               if (!UiCommand.diamondOn(var1, var4)) {
                  return;
               }

               var1.sendMessage(Message.raw("[Aetherfolk] Walking through all " + UiTest.names().size() + " screens, a new one every 6 seconds. /af ui stop ends it. Turn /af debug on first to see what was swapped."));
               UiTest.walk(var4, var2, var3, var5);
               break;
            case "stop":
               UiTest.stop(var4);
               var1.sendMessage(Message.raw("[Aetherfolk] Screen test stopped."));
               break;
            default:
               var1.sendMessage(Message.raw(UiCheck.report()));
         }

      }
   }

   private static final class Open extends AbstractPlayerCommand {
      private final RequiredArg<String> arg;

      Open() {
         super("open", "Open one test screen by name (see /af ui list).");
         this.requireNoPermission();
         this.arg = this.withRequiredArg("name", "a name from /af ui list", ArgTypes.STRING);
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         if (UiCommand.diamondOn(var1, var4)) {
            UiTest.stop(var4);
            String var10001 = UiTest.open(var4, var2, var3, (String)this.arg.get(var1));
            var1.sendMessage(Message.raw("[Aetherfolk] " + var10001));
         }
      }
   }
}
