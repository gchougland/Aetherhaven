package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.rts.RtsHostileQuery;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class MonsterWatch extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long CHECK_MS = 700L;
   private static final long PER_MONSTER_MS = 2000L;
   private final Map<Ref<EntityStore>, Long> next = new ConcurrentHashMap<>();
   private final Map<Ref<EntityStore>, Long> raised = new ConcurrentHashMap<>();
   private final Map<Ref<EntityStore>, Boolean> hostile = new ConcurrentHashMap<>();
   private boolean warned;
   private int logged;
   private int sweep;

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(TownVillagerBinding.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.alarm && var6.alarmOnSight && Switches.npcs()) {
         var var7 = var3.getReferenceTo(var2);
         long var8 = System.currentTimeMillis();
         Long var10 = (Long)this.next.get(var7);
         if (var10 == null || var8 >= var10) {
            this.next.put(var7, var8 + 700L + (long)(var7.hashCode() & 127));

            try {
               if ((++this.sweep & 2047) == 0) {
                  this.next.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                  this.raised.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                  this.hostile.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
               }

               if (Alarm.PANIC.containsKey(var7)) {
                  return;
               }

               TransformComponent var11 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
               if (var11 == null) {
                  return;
               }

               Vector3d var12 = var11.getPosition();
               var var13 = var4.getResource(NPCPlugin.get().getNpcSpatialResource());
               if (var13 == null) {
                  return;
               }

               var var14 = SpatialResource.<EntityStore>getThreadLocalReferenceList();
               var13.getSpatialStructure().collect(var12, var6.alarmSightRange, var14);

               for(var var19 : new ArrayList<>(var14)) {
                  if (var19 != null && var19.isValid() && !var19.equals(var7) && this.isHostile(var19, var4)) {
                     Long var20 = (Long)this.raised.get(var19);
                     if (var20 == null || var8 - var20 >= 2000L) {
                        TransformComponent var21 = (TransformComponent)var4.getComponent(var19, TransformComponent.getComponentType());
                        if (var21 != null && !(Math.abs(var21.getPosition().y - var12.y) > (double)6.0F) && Sight.sees(var7, var12, var19, var4, (double)220.0F)) {
                           Vector3d var22 = var21.getPosition();
                           this.raised.put(var19, var8);
                           Alarm.record(new Alarm.Event(var22.x, var22.y, var22.z, var22.x, var22.z, var8, false));
                           if (var6.lookDebug && this.logged++ < 30) {
                              NPCComponent var23 = (NPCComponent)var4.getComponent(var19, NPCComponent.getComponentType());
                              HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                              String var10001 = var23 == null ? "a creature" : var23.getRoleName();
                              var10000.log("[Aetherfolk] alarm: a villager saw " + var10001 + " " + Math.round(Math.sqrt(var22.distanceSquared(var12))) + " blocks away");
                           }

                           return;
                        }
                     }
                  }
               }
            } catch (Throwable var24) {
               if (!this.warned) {
                  this.warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] monster sighting problem (first shown; the alarm on hits carries on): " + String.valueOf(var24));
               }
            }

         }
      }
   }

   private boolean isHostile(Ref<EntityStore> var1, Store<EntityStore> var2) {
      Boolean var3 = (Boolean)this.hostile.get(var1);
      if (var3 == null) {
         boolean var4 = false;

         try {
            var4 = var2.getComponent(var1, TownVillagerBinding.getComponentType()) == null && var2.getComponent(var1, TownsfolkCharacterBinding.getComponentType()) == null && RtsHostileQuery.isAggressiveNpc(var1, var2);
         } catch (Throwable var6) {
         }

         var3 = var4;
         this.hostile.put(var1, var3);
      }

      return var3;
   }
}
