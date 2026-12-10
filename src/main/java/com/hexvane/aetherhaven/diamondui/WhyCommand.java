package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.tourist.TouristAutonomyState;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.StateSupport;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class WhyCommand extends AbstractPlayerCommand {
   WhyCommand() {
      super("why", "Tells what the nearest villager (within 16 blocks) is doing and who is walking it (read only).");
      this.requireNoPermission();
   }

   protected void execute(@Nonnull CommandContext var1, @Nonnull Store<EntityStore> var2, @Nonnull Ref<EntityStore> var3, @Nonnull PlayerRef var4, @Nonnull World var5) {
      TransformComponent var6 = (TransformComponent)var2.getComponent(var3, TransformComponent.getComponentType());
      if (var6 != null) {
         Vector3d var7 = var6.getPosition();
         var var8 = new Object() {
            Ref<EntityStore> ref = null;
            double distance = Double.MAX_VALUE;
         };
         var2.forEachChunk((ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
            for(int i = 0; i < chunk.size(); ++i) {
               if (chunk.getComponent(i, TownVillagerBinding.getComponentType()) != null) {
                  TransformComponent transform = chunk.getComponent(i, TransformComponent.getComponentType());
                  if (transform != null) {
                     double distance = transform.getPosition().distance(var7);
                     if (distance < (double)16.0F && distance < var8.distance) {
                        var8.ref = chunk.getReferenceTo(i);
                        var8.distance = distance;
                     }
                  }
               }
            }

         });
         Ref<EntityStore> var9 = var8.ref;
         if (var9 == null) {
            var1.sendMessage(Message.raw("[Aetherfolk] No villager within 16 blocks."));
         } else {
            NPCComponent var10 = (NPCComponent)var2.getComponent(var9, NPCComponent.getComponentType());
            TransformComponent var11 = (TransformComponent)var2.getComponent(var9, TransformComponent.getComponentType());
            VillagerAutonomyState var12 = (VillagerAutonomyState)var2.getComponent(var9, VillagerAutonomyState.getComponentType());
            Vector3d var13 = var11.getPosition();
            StringBuilder var14 = new StringBuilder();
            var14.append("[Aetherfolk] ").append(var10 == null ? "?" : var10.getRoleName()).append(" at ").append(Math.round(var13.x)).append(",").append(Math.round(var13.y)).append(",").append(Math.round(var13.z)).append(" (").append(Math.round(var8.distance)).append(" blocks from you)\n");
            String var15 = "?";

            try {
               StateSupport var16 = StateSupport.get(var9, var2);
               var15 = var16 == null ? "?" : var16.getStateName();
            } catch (Throwable var19) {
            }

            String var20;
            if (var15 != null && var15.startsWith("AetherhavenAutonomy")) {
               var20 = "walking to a place (Seek toward its leash point)";
            } else if (var15 != null && var15.startsWith("AetherhavenStandStill")) {
               var20 = "standing still (a chat, an idle, a pause or Aetherhaven holding it)";
            } else if ("Idle".equalsIgnoreCase(var15)) {
               var20 = "idle: the game's wander, short random walks within 4 blocks of its leash point";
            } else {
               var20 = "state " + var15;
            }

            var14.append("doing: ").append(var20).append("\n");
            if (var12 != null) {
               var14.append("Aetherhaven: phase ").append(var12.getPhase()).append(var12.getPhase() == 0 ? " (idle or at a job)" : (var12.getPhase() == 1 ? " (walking to a place)" : (var12.getPhase() == 2 ? " (at a place)" : "")));
               if (var12.getTargetPoiUuid() != null) {
                  var14.append(", place ").append(Math.round(Math.hypot(var12.getTargetX() - var13.x, var12.getTargetZ() - var13.z))).append(" blocks away");
               }

               String var17 = var12.getPathFailureReason();
               if (var17 != null && !var17.isEmpty()) {
                  var14.append(", last given up: ").append(var17);
               }

               var14.append("\n");
            }

            if (var10 != null && var10.getLeashPoint() != null) {
               Vector3d var21 = var10.getLeashPoint();
               var14.append("leash point (where the game walks it): ").append(Math.round(var21.x)).append(",").append(Math.round(var21.y)).append(",").append(Math.round(var21.z)).append(", ").append(String.format("%.1f", Math.hypot(var21.x - var13.x, var21.z - var13.z))).append(" blocks away\n");
            }

            TouristAutonomyState var22 = (TouristAutonomyState)var2.getComponent(var9, TouristAutonomyState.getComponentType());
            if (var22 != null) {
               var14.append("visitor: phase ").append(var22.getPhase()).append(var22.getPhase() == 1 ? " (walking to a place)" : (var22.getPhase() == 3 ? " (going home to its portal)" : ""));
               if (var22.getTargetPoiUuid() != null) {
                  var14.append(", place ").append(Math.round(Math.hypot(var22.getTargetX() - var13.x, var22.getTargetZ() - var13.z))).append(" blocks away");
               }

               var14.append(var22.hasTravelWaypoints() ? ", following waypoints" : ", no waypoints (walking straight at it)").append("\n");
            } else {
               var14.append(VillagerRouteSystem.describe(var9, var13));
            }

            if (TripGuard.trapped(var9)) {
               var14.append("\nno walking way out found twice: Aetherhaven may teleport it");
            }

            if (Pause.active(var9, System.currentTimeMillis())) {
               var14.append("\nheld for a moment (a pause on the way, or waiting for its route)");
            }

            String var18 = var14.toString();
            var1.sendMessage(Message.raw(var18));
            ((HytaleLogger.Api)HytaleLogger.forEnclosingClass().atInfo()).log(var18);
         }
      }
   }
}
