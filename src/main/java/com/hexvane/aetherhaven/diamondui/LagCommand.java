package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class LagCommand extends AbstractCommandCollection {
   LagCommand() {
      super("lag", "Lag help: count (entities per chunk column) or watch (2 minutes measuring saves, NPC moves, memory; read only).");
      this.requireNoPermission();
      this.addSubCommand(new Count());
      this.addSubCommand(new Watch());
   }

   private static String kind(ArchetypeChunk<EntityStore> var0, int var1) {
      if (var0.getComponent(var1, Player.getComponentType()) != null) {
         return "player";
      } else {
         ItemComponent var2 = (ItemComponent)var0.getComponent(var1, ItemComponent.getComponentType());
         if (var2 != null) {
            ItemStack var5 = var2.getItemStack();
            String var10000 = var5 == null ? "item" : var5.getItemId();
            return "dropped " + var10000;
         } else if (var0.getComponent(var1, ProjectileComponent.getComponentType()) != null) {
            return "projectile";
         } else {
            NPCComponent var3 = (NPCComponent)var0.getComponent(var1, NPCComponent.getComponentType());
            if (var3 != null) {
               return "npc " + var3.getRoleName();
            } else {
               ModelComponent var4 = (ModelComponent)var0.getComponent(var1, ModelComponent.getComponentType());
               return var4 != null && var4.getModel() != null && var4.getModel().getModelAssetId() != null ? "model " + var4.getModel().getModelAssetId() : "other";
            }
         }
      }
   }

   private static int sum(Map<String, Integer> var0) {
      int var1 = 0;

      for(int var3 : var0.values()) {
         var1 += var3;
      }

      return var1;
   }

   private static String top(Map<String, Integer> var0, int var1) {
      ArrayList<Map.Entry<String, Integer>> var2 = new ArrayList<>(var0.entrySet());
      var2.sort((var0x, var1x) -> Integer.compare(var1x.getValue(), var0x.getValue()));
      StringBuilder var3 = new StringBuilder();

      for(int var4 = 0; var4 < Math.min(var1, var2.size()); ++var4) {
         if (var4 > 0) {
            var3.append(", ");
         }

         var3.append(var2.get(var4).getValue()).append(" ").append(var2.get(var4).getKey());
      }

      return var3.toString();
   }

   private static final class Watch extends AbstractPlayerCommand {
      Watch() {
         super("watch", "Measures for 2 minutes what the chunk saves, NPC moves and memory are doing, then reports (read only).");
         this.requireNoPermission();
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         if (LagProbe.start(var5, var4)) {
            var1.sendMessage(Message.raw("[Aetherfolk] Watching for 2 minutes. Play as usual near your town; the report comes here and into the server log (LAG WATCH REPORT)."));
         } else {
            var1.sendMessage(Message.raw("[Aetherfolk] A watch is already running; its report comes when it is done."));
         }

      }
   }

   private static final class Count extends AbstractPlayerCommand {
      Count() {
         super("count", "Counts the entities in your world per chunk column and names the busiest ones (read only).");
         this.requireNoPermission();
      }

      protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
         HashMap<Long, Map<String, Integer>> var6 = new HashMap<>();
         HashMap<String, Integer> var7 = new HashMap<>();
         int[] var8 = new int[]{0, 0};
         var2.forEachChunk((var3x, var4x) -> {
            for(int var5x = 0; var5x < var3x.size(); ++var5x) {
               String var6x;
               try {
                  var6x = LagCommand.kind(var3x, var5x);
               } catch (Throwable var11) {
                  var6x = "unknown";
               }

               var7.merge(var6x, 1, Integer::sum);
               TransformComponent var7x = (TransformComponent)var3x.getComponent(var5x, TransformComponent.getComponentType());
               Vector3d var8x = var7x == null ? null : var7x.getPosition();
               if (var8x == null) {
                  int var10002 = var8[1]++;
               } else {
                  int var12 = var8[0]++;
                  long var9 = (long)((int)Math.floor(var8x.x) >> 5) << 32 | (long)((int)Math.floor(var8x.z) >> 5) & 4294967295L;
                  var6.computeIfAbsent(var9, (var0) -> new HashMap<>()).merge(var6x, 1, Integer::sum);
               }
            }

         });
         Runtime var9 = Runtime.getRuntime();
         long var10 = var9.totalMemory() - var9.freeMemory() >> 20;
         long var12 = var9.maxMemory() >> 20;
         StringBuilder var14 = new StringBuilder();
         var14.append("[Aetherfolk] World '").append(var5.getName()).append("': ").append(var8[0] + var8[1]).append(" entities in ").append(var6.size()).append(" chunk columns. Memory ").append(var10).append(" of ").append(var12).append(" MB.\n");
         var14.append("Most common: ").append(LagCommand.top(var7, 8)).append("\n");
         ArrayList<Map.Entry<Long, Map<String, Integer>>> var15 = new ArrayList<>(var6.entrySet());
         var15.sort((var0, var1x) -> Integer.compare(LagCommand.sum(var1x.getValue()), LagCommand.sum(var0.getValue())));
         var14.append("Busiest columns (block x, z of the corner):\n");

         for(int var16 = 0; var16 < Math.min(8, var15.size()); ++var16) {
            long var17 = var15.get(var16).getKey();
            int var19 = (int)(var17 >> 32);
            int var20 = (int)var17;
            var14.append("  ").append(var19 * 32).append(", ").append(var20 * 32).append(": ").append(LagCommand.sum(var15.get(var16).getValue())).append(" - ").append(LagCommand.top(var15.get(var16).getValue(), 4)).append("\n");
         }

         String var21 = var14.toString().trim();
         var1.sendMessage(Message.raw(var21));
         ((HytaleLogger.Api)HytaleLogger.forEnclosingClass().atInfo()).log(var21);
      }
   }
}
