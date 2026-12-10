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
import java.nio.file.Path;
import javax.annotation.Nonnull;

final class LinesCommand extends AbstractCommandCollection {
   LinesCommand() {
      super("lines", "The villagers' own lines: status, reload (read the files again), export (copy them to the mod folder to edit).");
      this.addSubCommand(new Sub("status", "How many lines are loaded and from where.", true));
      this.addSubCommand(new Sub("reload", "Read the lines files again (your copy in the mod folder wins).", false));
      this.addSubCommand(new Sub("export", "Copy the built-in lines files to the mod folder, to edit them.", false));
   }

   private static final class Sub extends AbstractPlayerCommand {
      private final String what;

      Sub(String var1, String var2, boolean var3) {
         super(var1, var2);
         this.what = var1;
         if (var3) {
            this.requireNoPermission();
         }

      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         String var10000;
         switch (this.what) {
            case "reload" -> var10000 = LineBook.load((Path)null);
            case "export" -> var10000 = LineBook.export();
            default -> var10000 = LineBook.stats();
         }

         String var6 = var10000;
         var1.sendMessage(Message.raw("[Aetherfolk] Lines: " + var6));
      }
   }
}
