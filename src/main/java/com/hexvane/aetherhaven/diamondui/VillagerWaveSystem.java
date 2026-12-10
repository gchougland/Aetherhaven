package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerAutonomySystem;
import com.hexvane.aetherhaven.npc.NpcAnimationPlayback;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.questboard.RescueCampService;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.villager.VillagerBefriendableResolver;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class VillagerWaveSystem extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long CHECK_MS = 600L;
   private final Set<Dependency<EntityStore>> deps;
   private final Map<Ref<EntityStore>, Long> nextCheck;
   private final Map<String, Long> waved;
   private int prune;
   private int tickCounter;
   private boolean warned;
   private int logged;

   VillagerWaveSystem() {
      this.deps = Set.of(new SystemDependency<>(Order.AFTER, VillagerAutonomySystem.class));
      this.nextCheck = new ConcurrentHashMap<>();
      this.waved = new ConcurrentHashMap<>();
   }

   @Nonnull
   public Set<Dependency<EntityStore>> getDependencies() {
      return this.deps;
   }

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(VillagerAutonomyState.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType(), TownVillagerBinding.getComponentType(), UUIDComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.wave && Switches.npcs()) {
         try {
            this.run(var6, var2, var3, var4, var5);
         } catch (Throwable var8) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var8)).log("[Aetherfolk] waving problem (first occurrence shown): " + String.valueOf(var8));
            }
         }
      }

   }

   static boolean facing(TransformComponent var0, double var1, double var3) {
      if (var1 * var1 + var3 * var3 < (double)4.0F) {
         return true;
      } else {
         double var5 = (double)PhysicsMath.headingFromDirection(var1, var3);
         return Math.abs(GazeBrain.wrap(var5 - (double)var0.getRotation().yaw())) <= Math.toRadians((double)110.0F);
      }
   }

   private void run(Config var1, int var2, ArchetypeChunk<EntityStore> var3, Store<EntityStore> var4, CommandBuffer<EntityStore> var5) {
      var var6 = var3.getReferenceTo(var2);
      if ((++this.tickCounter & 2047) == 0) {
         this.nextCheck.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
      }

      long var7 = System.currentTimeMillis();
      Long var9 = (Long)this.nextCheck.get(var6);
      if (var9 == null || var7 >= var9) {
         this.nextCheck.put(var6, var7 + 600L + (long)(var6.hashCode() & 127));
         VillagerAutonomyState var10 = (VillagerAutonomyState)var3.getComponent(var2, VillagerAutonomyState.getComponentType());
         NPCComponent var11 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
         TransformComponent var12 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
         TownVillagerBinding var13 = (TownVillagerBinding)var3.getComponent(var2, TownVillagerBinding.getComponentType());
         UUIDComponent var14 = (UUIDComponent)var3.getComponent(var2, UUIDComponent.getComponentType());
         if (var10 != null && var11 != null && var12 != null && var13 != null && var14 != null) {
            int var15 = var10.getPhase();
            if ((var15 == 0 || var15 == 1) && !RescueCampService.isTied(var14.getUuid()) && !NpcFaceVisuals.isInInteractionDialogue(var6, var11) && !Alarm.PANIC.containsKey(var6) && !AhBusy.busy(var6, var4) && Voice.free(var6, System.currentTimeMillis()) && var4.getComponent(var6, MountedComponent.getComponentType()) == null) {
               AetherhavenPlugin var16 = AetherhavenPlugin.get();
               if (var16 != null && VillagerBefriendableResolver.isBefriendable(var4, var6, var16)) {
                  ActiveAnimationComponent var17 = (ActiveAnimationComponent)var4.getComponent(var6, ActiveAnimationComponent.getComponentType());
                  if (var17 != null) {
                     String[] var18 = var17.getActiveAnimations();
                     if (var18 != null) {
                        int var19 = AnimationSlot.Status.ordinal();
                        if (var19 < var18.length && var18[var19] != null && !var18[var19].isBlank()) {
                           return;
                        }
                     }
                  }

                  World var47 = ((EntityStore)var4.getExternalData()).getWorld();
                  if (var47 != null) {
                     TownManager var48 = AetherhavenWorldRegistries.getOrCreateTownManager(var47, var16);
                     TownRecord var20 = var48 == null ? null : var48.getTown(var13.getTownId());
                     if (var20 != null) {
                        Vector3d var21 = var12.getPosition();
                        SpatialResource<Ref<EntityStore>, EntityStore> var22 = var4.getResource(EntityModule.get().getPlayerSpatialResourceType());
                        if (var22 != null) {
                           List<Ref<EntityStore>> var23 = SpatialResource.getThreadLocalReferenceList();
                           var22.getSpatialStructure().collect(var21, var1.waveRange, var23);
                           long var24 = VillagerReputationService.currentGameEpochDay(var4);
                           if ((++this.prune & 1023) == 0) {
                              this.waved.values().removeIf((var2x) -> var2x == null || var2x != var24);
                           }

                           UUID var26 = var14.getUuid();
                           double var27 = Double.MAX_VALUE;
                           String var29 = null;
                           Ref<EntityStore> var30 = null;

                           for(Ref<EntityStore> var33 : var23) {
                              if (var33 != null && var33.isValid()) {
                                 UUIDComponent var34 = (UUIDComponent)var4.getComponent(var33, UUIDComponent.getComponentType());
                                 TransformComponent var35 = (TransformComponent)var4.getComponent(var33, TransformComponent.getComponentType());
                                 if (var34 != null && var35 != null) {
                                    String var10000 = String.valueOf(var26);
                                    String var36 = var10000 + ":" + String.valueOf(var34.getUuid());
                                    Long var37 = (Long)this.waved.get(var36);
                                    if ((var37 == null || var37 != var24) && VillagerReputationService.peekReputation(var20, var34.getUuid(), var26) >= var1.waveMinReputation) {
                                       Vector3d var38 = var35.getPosition();
                                       double var39 = var38.x - var21.x;
                                       double var41 = var38.y - var21.y;
                                       double var43 = var38.z - var21.z;
                                       double var45 = var39 * var39 + var41 * var41 + var43 * var43;
                                       if (var45 <= var1.waveRange * var1.waveRange && var45 < var27 && (!var1.waveFacing || Sight.sees(var6, var21, var33, var4, (double)180.0F))) {
                                          var27 = var45;
                                          var29 = var36;
                                          var30 = var33;
                                       }
                                    }
                                 }
                              }
                           }

                           if (var29 != null) {
                              this.waved.put(var29, var24);
                              NpcAnimationPlayback.play(var6, var11, AnimationSlot.Status, "Wave", var5);
                              Voice.hold(var6, "wave", 2500L, System.currentTimeMillis());
                              AhBusy.claimWave(var6, 2500L);
                              LookFocus.set(var6, var30, System.currentTimeMillis() + 2500L + 500L);
                              if (var1.debug && this.logged++ < 40) {
                                 HytaleLogger.Api var49 = (HytaleLogger.Api)LOG.atInfo();
                                 String var10001 = String.valueOf(var26);
                                 var49.log("[Aetherfolk] villager " + var10001 + " waved at a player " + Math.round(Math.sqrt(var27)) + " blocks away (game day " + var24 + ", " + (var15 == 0 ? "standing" : "walking") + ")");
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      }

   }
}
