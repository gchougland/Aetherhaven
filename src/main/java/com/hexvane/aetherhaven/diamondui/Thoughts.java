package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.villager.VillagerNeeds;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.builtin.weather.components.WeatherTracker;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent.Hotbar;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class Thoughts extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final Random RND = new Random();
   private final Map<Ref<EntityStore>, Long> due = new ConcurrentHashMap<>();
   private int sweep;
   private boolean warned;

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType(), TownVillagerBinding.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      long var6 = Load.start();

      try {
         this.tickOne(var1, var2, var3, var4, var5);
      } finally {
         Load.add(2, var6);
      }

   }

   private void tickOne(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.bubbles && var6.bubbleThoughts && Switches.npcs()) {
         try {
            var var7 = var3.getReferenceTo(var2);
            long var8 = System.currentTimeMillis();
            Long var10 = (Long)this.due.get(var7);
            if (var10 != null && var8 < var10) {
               return;
            }

            if ((++this.sweep & 2047) == 0) {
               this.due.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            }

            if (var10 == null) {
               this.due.put(var7, var8 + 4000L + (long)RND.nextInt(20000));
               return;
            }

            NPCComponent var11 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
            TransformComponent var12 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
            TownVillagerBinding var13 = (TownVillagerBinding)var3.getComponent(var2, TownVillagerBinding.getComponentType());
            if (var11 == null || var12 == null || var13 == null) {
               return;
            }

            boolean var14 = var4.getComponent(var7, MountedComponent.getComponentType()) != null;
            boolean var15 = eating(var4, var7);
            if ((var14 || var15) && !NpcFaceVisuals.isInInteractionDialogue(var7, var11) && !Gossip.inChat(var7) && !Alarm.PANIC.containsKey(var7) && !Bubbles.speaking(var7) && Bubbles.sinceLast(var7, var8) >= 20000L && Voice.free(var7, var8) && !AhBusy.theirBubbleUp(var7) && nearestPlayer(var4, var12.getPosition(), var6.bubbleThoughtRange) >= (double)0.0F && RND.nextDouble() < 0.6) {
               String var16 = LineBook.pick(LineBook.who(var7, var4), var15 ? "t_eat" : "t_sit", RND);
               World var17 = ((EntityStore)var4.getExternalData()).getWorld();
               if (var16 != null && var17 != null && Bubbles.activeNear(var17, var12.getPosition(), var6.bubbleThoughtRange + var6.bubbleCrowdRadius) < var6.bubbleMaxNear) {
                  Bubbles.show(var7, var17, var7, (UUID)null, var16, Bubbles.Kind.THOUGHT, false);
                  this.due.put(var7, var8 + (long)((double)1000.0F * (var6.bubbleThoughtMinSeconds + RND.nextDouble() * Math.max((double)0.0F, var6.bubbleThoughtMaxSeconds - var6.bubbleThoughtMinSeconds))));
                  return;
               }
            }

            if (NpcFaceVisuals.isInInteractionDialogue(var7, var11) || Gossip.inChat(var7) || Alarm.PANIC.containsKey(var7) || AhBusy.busy(var7, var4) || Bubbles.speaking(var7) || Bubbles.sinceLast(var7, var8) < 20000L || !Voice.free(var7, var8) || AhBusy.theirBubbleUp(var7)) {
               this.due.put(var7, var8 + 6000L);
               return;
            }

            double var25 = nearestPlayer(var4, var12.getPosition(), var6.bubbleThoughtRange);
            if (var25 < (double)0.0F) {
               this.due.put(var7, var8 + 2500L + (long)RND.nextInt(2500));
               return;
            }

            VillagerAutonomyState var18 = (VillagerAutonomyState)var3.getComponent(var2, VillagerAutonomyState.getComponentType());
            if (var18 != null && var18.getPhase() != 0 && var18.getPhase() != 1) {
               this.due.put(var7, var8 + 5000L);
               return;
            }

            VillagerNeeds var19 = (VillagerNeeds)var3.getComponent(var2, VillagerNeeds.getComponentType());
            float var20 = dayProgress(var4);
            boolean var21 = raining(var4, var12.getPosition(), var6.bubbleThoughtRange);
            String var22 = LineBook.thought(LineBook.who(var7, var4), var19 == null ? 100.0F : var19.getHunger(), var19 == null ? 100.0F : var19.getEnergy(), var19 == null ? 100.0F : var19.getFun(), var21, var20, seasonal(var4, var12.getPosition(), var6.bubbleThoughtRange), RND);
            if (var22 == null) {
               var22 = choose(var19 == null ? 100.0F : var19.getHunger(), var19 == null ? 100.0F : var19.getEnergy(), var19 == null ? 100.0F : var19.getFun(), var21, var20, var13.getKind(), var25, RND);
            }

            World var23 = ((EntityStore)var4.getExternalData()).getWorld();
            if (var23 != null && Bubbles.activeNear(var23, var12.getPosition(), var6.bubbleThoughtRange + var6.bubbleCrowdRadius) >= var6.bubbleMaxNear) {
               this.due.put(var7, var8 + 5000L + (long)RND.nextInt(5000));
               return;
            }

            if (var23 != null && var22 != null) {
               Bubbles.show(var7, var23, var7, (UUID)null, var22, Bubbles.Kind.THOUGHT, false);
            }

            this.due.put(var7, var8 + (long)((double)1000.0F * (var6.bubbleThoughtMinSeconds + RND.nextDouble() * Math.max((double)0.0F, var6.bubbleThoughtMaxSeconds - var6.bubbleThoughtMinSeconds))));
         } catch (Throwable var24) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] villager thoughts problem (first occurrence shown; the villagers carry on): " + String.valueOf(var24));
            }
         }

      }
   }

   static String testAll(Store<EntityStore> var0, World var1, PlayerRef var2) {
      Config var3 = AetherhavenWalkPlugin.config();
      if (var2 != null && var2.getTransform() != null) {
         Vector3d var4 = var2.getTransform().getPosition();
         float var5 = dayProgress(var0);
         boolean var6 = raining(var0, var4, (double)5.0F);
         ArrayList<TestHit> var7 = new ArrayList<>();
         var0.forEachChunk(Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType()), (BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>>)((var2x, var3x) -> {
            for(int var4x = 0; var4x < var2x.size(); ++var4x) {
               try {
                  TransformComponent transform = (TransformComponent)var2x.getComponent(var4x, TransformComponent.getComponentType());
                  Vector3d pos = transform.getPosition();
                  double var7x = pos.x - var4.x;
                  double var9 = pos.y - var4.y;
                  double var11 = pos.z - var4.z;
                  if (!(var7x * var7x + var9 * var9 + var11 * var11 > (double)3600.0F)) {
                     TownVillagerBinding var13 = (TownVillagerBinding)var2x.getComponent(var4x, TownVillagerBinding.getComponentType());
                     VillagerNeeds var14 = (VillagerNeeds)var2x.getComponent(var4x, VillagerNeeds.getComponentType());
                     var7.add(new TestHit(var2x.getReferenceTo(var4x), var14, var13 == null ? null : var13.getKind(), Math.sqrt(var7x * var7x + var9 * var9 + var11 * var11), ((NPCComponent)var2x.getComponent(var4x, NPCComponent.getComponentType())).getRoleName()));
                  }
               } catch (Throwable var15) {
               }
            }

         }));
         var7.sort((var0x, var1x) -> Double.compare(var0x.dist(), var1x.dist()));
         TreeMap<String, Integer> var8 = new TreeMap<>();
         int var9 = 0;

         for(TestHit var11 : var7) {
            var var12 = var11.ref();
            VillagerNeeds var13 = var11.needs();
            String var14 = LineBook.thought(LineBook.who(var12, var0), var13 == null ? 100.0F : var13.getHunger(), var13 == null ? 100.0F : var13.getEnergy(), var13 == null ? 100.0F : var13.getFun(), var6, var5, RND);
            String var15 = var14 != null ? var14 : choose(var13 == null ? 100.0F : var13.getHunger(), var13 == null ? 100.0F : var13.getEnergy(), var13 == null ? 100.0F : var13.getFun(), var6, var5, var11.kind(), (double)-1.0F, RND);
            var8.merge(var14 != null ? "own" : BubbleLines.groupOf(var15), 1, Integer::sum);
            long var16 = 250L * (long)(var9++);
            HytaleServer.get().getTaskScheduler().schedule(() -> var1.execute(() -> {
                  if (var12.isValid()) {
                     Bubbles.show(var12, var1, var12, (UUID)null, var15, Bubbles.Kind.THOUGHT, false);
                  }

               }), var16, TimeUnit.MILLISECONDS);
            if (var3.debug) {
               HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
               String var18 = String.valueOf((Object)var11.role());
               var10000.log("[Aetherfolk] bubble test: " + var18 + (var11.kind() == null ? "" : " (" + String.valueOf((Object)var11.kind()) + ")") + " thinks '" + var15 + "'");
            }
         }

         return var9 + " NPCs within 60 blocks get a thought, one every quarter second (now: " + (var6 ? "raining" : "dry") + ", " + (Ambience.isNight(var5) ? "night" : "day") + "). What they think about: " + String.valueOf(var8) + ".";
      } else {
         return "no player position";
      }
   }

   static String choose(float var0, float var1, float var2, boolean var3, float var4, String var5, double var6, Random var8) {
      double var9 = var8.nextDouble();
      BubbleLines.Mood var11 = BubbleLines.mood(var0, var1, var2, var3, var4, var9);
      boolean var12 = var11 == BubbleLines.Mood.HUNGRY || var11 == BubbleLines.Mood.TIRED || var11 == BubbleLines.Mood.BORED;
      boolean var13 = var4 >= 0.25F && var4 < 0.75F;
      if (!var12 && var13 && var8.nextDouble() < 0.35) {
         String var14 = BubbleLines.job(var5, var8);
         if (var14 != null) {
            return var14;
         }
      }

      return BubbleLines.pick(var11, var8);
   }

   static double nearestPlayer(Store<EntityStore> var0, Vector3d var1, double var2) {
      SpatialResource<Ref<EntityStore>, EntityStore> var4 = var0.getResource(EntityModule.get().getPlayerSpatialResourceType());
      if (var4 == null) {
         return (double)-1.0F;
      } else {
         List<Ref<EntityStore>> var5 = SpatialResource.getThreadLocalReferenceList();
         var4.getSpatialStructure().collect(var1, var2, var5);
         double var6 = (double)-1.0F;

         for(Ref<EntityStore> var10 : var5) {
            if (var10 != null && var10.isValid()) {
               TransformComponent var11 = (TransformComponent)var0.getComponent(var10, TransformComponent.getComponentType());
               if (var11 != null) {
                  Vector3d var12 = var11.getPosition();
                  double var13 = Math.sqrt((var12.x - var1.x) * (var12.x - var1.x) + (var12.y - var1.y) * (var12.y - var1.y) + (var12.z - var1.z) * (var12.z - var1.z));
                  if (var13 <= var2 && (var6 < (double)0.0F || var13 < var6)) {
                     var6 = var13;
                  }
               }
            }
         }

         return var6;
      }
   }

   static boolean eating(Store<EntityStore> var0, Ref<EntityStore> var1) {
      try {
         InventoryComponent.Hotbar var2 = (InventoryComponent.Hotbar)var0.getComponent(var1, Hotbar.getComponentType());
         ItemStack var3 = var2 == null ? null : var2.getActiveItem();
         String var4 = var3 != null && !ItemStack.isEmpty(var3) ? var3.getItemId() : null;
         return var4 != null && (var4.startsWith("Food_") || var4.equals("Plant_Crop_Corn_Item"));
      } catch (Throwable var5) {
         return false;
      }
   }

   static boolean seasonal(Store<EntityStore> var0, Vector3d var1, double var2) {
      String var4 = weatherNear(var0, var1, var2);
      if (var4 == null || !var4.contains("storm") && !var4.contains("thunder") && !var4.contains("snow") && !var4.contains("blizzard")) {
         try {
            WorldTimeResource var5 = (WorldTimeResource)var0.getResource(WorldTimeResource.getResourceType());
            return var5 != null && AetherhavenCalendar.from(var5.getGameDateTime()).dayOfSeason() <= 1;
         } catch (Throwable var6) {
            return false;
         }
      } else {
         return true;
      }
   }

   static String weatherNear(Store<EntityStore> var0, Vector3d var1, double var2) {
      try {
         SpatialResource<Ref<EntityStore>, EntityStore> var4 = var0.getResource(EntityModule.get().getPlayerSpatialResourceType());
         if (var4 == null) {
            return null;
         }

         List<Ref<EntityStore>> var5 = SpatialResource.getThreadLocalReferenceList();
         var4.getSpatialStructure().collect(var1, var2, var5);

         for(Ref<EntityStore> var8 : var5) {
            if (var8 != null && var8.isValid()) {
               WeatherTracker var9 = (WeatherTracker)var0.getComponent(var8, WeatherTracker.getComponentType());
               if (var9 != null) {
                  Weather var10 = (Weather)Weather.getAssetMap().getAsset(var9.getWeatherIndex());
                  return var10 != null && var10.getId() != null ? var10.getId().toLowerCase(Locale.ROOT) : null;
               }
            }
         }
      } catch (Throwable var11) {
      }

      return null;
   }

   static boolean raining(Store<EntityStore> var0, Vector3d var1, double var2) {
      try {
         SpatialResource<Ref<EntityStore>, EntityStore> var4 = var0.getResource(EntityModule.get().getPlayerSpatialResourceType());
         if (var4 == null) {
            return false;
         }

         List<Ref<EntityStore>> var5 = SpatialResource.getThreadLocalReferenceList();
         var4.getSpatialStructure().collect(var1, var2, var5);

         for(Ref<EntityStore> var8 : var5) {
            if (var8 != null && var8.isValid()) {
               WeatherTracker var9 = (WeatherTracker)var0.getComponent(var8, WeatherTracker.getComponentType());
               if (var9 != null) {
                  Weather var10 = (Weather)Weather.getAssetMap().getAsset(var9.getWeatherIndex());
                  if (var10 != null && var10.getId() != null) {
                     String var11 = var10.getId().toLowerCase(Locale.ROOT);
                     return var11.contains("rain") || var11.contains("storm") || var11.contains("thunder") || var11.contains("drizzle");
                  }

                  return false;
               }
            }
         }
      } catch (Throwable var12) {
      }

      return false;
   }

   static float dayProgress(Store<EntityStore> var0) {
      try {
         WorldTimeResource var1 = (WorldTimeResource)var0.getResource(WorldTimeResource.getResourceType());
         return var1 == null ? 0.5F : var1.getDayProgress();
      } catch (Throwable var2) {
         return 0.5F;
      }
   }

   private static record TestHit(Ref<EntityStore> ref, VillagerNeeds needs, String kind, double dist, String role) {
   }
}
