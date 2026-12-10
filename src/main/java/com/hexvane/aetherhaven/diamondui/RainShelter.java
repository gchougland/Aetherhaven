package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.poi.PoiEntry;
import com.hexvane.aetherhaven.poi.PoiRegistry;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class RainShelter extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final Random RND = new Random();
   private static final List<String> LINES = List.of("Rain again! Inside I go.", "I'm getting soaked!", "Ugh, my boots...", "Time to get out of this rain.");
   private final Set<Dependency<EntityStore>> deps;
   private final Map<Ref<EntityStore>, Long> next;
   private boolean warned;
   private int logged;
   private int sweep;

   RainShelter() {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, VillagerAutonomySystem.class));
      this.next = new ConcurrentHashMap<>();
   }

   @Nonnull
   public Set<Dependency<EntityStore>> getDependencies() {
      return this.deps;
   }

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(VillagerAutonomyState.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType(), TownVillagerBinding.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.rainShelter && Switches.npcs()) {
         var var7 = var3.getReferenceTo(var2);
         long var8 = System.currentTimeMillis();
         Long var10 = (Long)this.next.get(var7);
         if (var10 == null || var8 >= var10) {
            this.next.put(var7, var8 + 5000L + (long)RND.nextInt(3000));

            try {
               if ((++this.sweep & 2047) == 0) {
                  this.next.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
               }

               NPCComponent var11 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
               TransformComponent var12 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
               VillagerAutonomyState var13 = (VillagerAutonomyState)var3.getComponent(var2, VillagerAutonomyState.getComponentType());
               TownVillagerBinding var14 = (TownVillagerBinding)var3.getComponent(var2, TownVillagerBinding.getComponentType());
               World var15 = ((EntityStore)var4.getExternalData()).getWorld();
               if (var11 == null || var12 == null || var13 == null || var14 == null || var14.getTownId() == null || var15 == null) {
                  return;
               }

               Vector3d var16 = var12.getPosition();
               if (var13.getPhase() != 0 || var13.isFillingEnergy() || NpcFaceVisuals.isInInteractionDialogue(var7, var11) || Alarm.PANIC.containsKey(var7) || Gossip.inChat(var7) || WorldIdles.busy(var7) || var4.getComponent(var7, MountedComponent.getComponentType()) != null) {
                  return;
               }

               if (!Thoughts.raining(var4, var16, (double)48.0F) || roofed(var15, var16)) {
                  return;
               }

               if (RND.nextDouble() >= var6.rainShelterChance) {
                  return;
               }

               PoiEntry var17 = shelter(var6, var15, var14, var16);
               if (var17 == null) {
                  return;
               }

               double var18 = (double)var17.getX() + (double)0.5F;
               double var20 = (double)var17.getY() + 0.02;
               double var22 = (double)var17.getZ() + (double)0.5F;
               var13.setPhase(1);
               var13.resetAutonomyStallTracking();
               var13.setTravelTarget(var18, var20, var22, var17.getId());
               var13.setPathFailureReason("");
               var13.setTravelStuckTicks(0);
               var13.clearTravelWaypoints();
               var5.putComponent(var7, VillagerAutonomyState.getComponentType(), var13);
               var11.setLeashPoint(new Vector3d(var18, var20, var22));
               VillagerAutonomySystem.applyAutonomyRoleState(var7, var11, var5);
               var5.putComponent(var7, NPCComponent.getComponentType(), var11);
               this.next.put(var7, var8 + (long)(var6.rainShelterMinutes * (double)60000.0F));
               if (var6.bubbles && RND.nextDouble() < 0.4 && !Bubbles.speaking(var7) && Thoughts.nearestPlayer(var4, var16, var6.bubbleLineRange) >= (double)0.0F) {
                  String var24 = LineBook.textOr(var7, var4, "t_rainhome", RND, LINES);
                  var15.execute(() -> {
                     if (var7.isValid()) {
                        Bubbles.show(var7, var15, var7, (UUID)null, var24, Bubbles.Kind.THOUGHT, false);
                     }

                  });
               }

               if (var6.lookDebug && this.logged++ < 30) {
                  HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                  String var10001 = var11.getRoleName();
                  var10000.log("[Aetherfolk] rain: " + var10001 + " heads indoors (" + Math.round(Math.hypot(var18 - var16.x, var22 - var16.z)) + " blocks)");
               }
            } catch (Throwable var25) {
               if (!this.warned) {
                  this.warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] rain shelter problem (first shown): " + String.valueOf(var25));
               }
            }

         }
      }
   }

   private static PoiEntry shelter(Config var0, World var1, TownVillagerBinding var2, Vector3d var3) {
      AetherhavenPlugin var4 = AetherhavenPlugin.get();
      PoiRegistry var5 = var4 == null ? null : AetherhavenWorldRegistries.getPoiRegistry(var1);
      if (var5 == null) {
         return null;
      } else {
         PoiEntry var6 = null;
         double var7 = var0.rainShelterRange * var0.rainShelterRange;

         for(PoiEntry var10 : var5.listByTown(var2.getTownId())) {
            if (var10.getPlotId() != null && !(Math.abs((double)var10.getY() - var3.y) > (double)8.0F)) {
               double var11 = (double)var10.getX() + (double)0.5F - var3.x;
               double var13 = (double)var10.getZ() + (double)0.5F - var3.z;
               double var15 = var11 * var11 + var13 * var13;
               if (!(var15 >= var7) && !var10.getTags().contains("FESTIVAL_EPHEMERAL") && !var10.getTags().contains("FEAST_EPHEMERAL") && roofed(var1, new Vector3d((double)var10.getX() + (double)0.5F, (double)var10.getY(), (double)var10.getZ() + (double)0.5F))) {
                  var7 = var15;
                  var6 = var10;
               }
            }
         }

         return var6;
      }
   }

   static boolean roofed(World var0, Vector3d var1) {
      int var2 = (int)Math.floor(var1.x);
      int var3 = (int)Math.floor(var1.z);
      int var4 = (int)Math.floor(var1.y) + 2;

      for(int var5 = var4; var5 < var4 + 10; ++var5) {
         BlockType var6 = ChunkSectionBlockUtil.blockType(var0, var2, var5, var3);
         if (var6 != null && var6 != BlockType.EMPTY) {
            return true;
         }
      }

      return false;
   }
}
