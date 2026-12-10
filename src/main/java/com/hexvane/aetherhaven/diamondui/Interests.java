package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.shopspot.ShopSpotRecord;
import com.hexvane.aetherhaven.shopspot.ShopSpotRegistry;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

final class Interests {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long SHOP_REFRESH_MS = 10000L;
   private static final int MAX_PLACED = 96;
   private static final Map<World, Shops> SHOPS = new ConcurrentHashMap<>();
   private static final Map<World, ArrayDeque<double[]>> PLACED = new ConcurrentHashMap<>();
   private static volatile boolean warned;
   private static final Set<String> INSPECTED = ConcurrentHashMap.newKeySet();

   private Interests() {
   }

   static void add(Config var0, List<GazeBrain.Cand> var1, Ref<EntityStore> var2, Vector3d var3, Store<EntityStore> var4, GazeBrain.Npc var5, long var6) {
      if (var0.lookInterests) {
         try {
            World var8 = ((EntityStore)var4.getExternalData()).getWorld();
            long var9 = (long)(var0.interestForgetSeconds * (double)1000.0F);
            Shops var11 = var8 == null ? null : shops(var8, var6);
            if (var11 != null) {
               double var12 = var0.interestShopRange;

               for(double[] var15 : var11.spots()) {
                  double var16 = var15[0] - var3.x;
                  double var18 = var15[2] - var3.z;
                  if (!(var16 * var16 + var18 * var18 > var12 * var12) && !(Math.abs(var15[1] - var3.y) > (double)3.0F)) {
                     int var10000 = (int)Math.floor(var15[0]);
                     String var20 = "shop:" + var10000 + "," + (int)Math.floor(var15[1]) + "," + (int)Math.floor(var15[2]);
                     if (!recent(var5, var20, var6, var9)) {
                        boolean var21 = var15[3] > (double)0.5F;
                        GazeBrain.Cand var22 = point(var20, var15[0], var15[1] + 0.9, var15[2], var12);
                        var22.chance = var21 ? var0.interestSaleChance : var0.interestShopChance;
                        var22.bonus = var21 ? (double)0.5F : 0.2;
                        var22.holdMin = var21 ? (double)2.0F : (double)1.5F;
                        var22.holdMax = var21 ? (double)3.0F : (double)2.0F;
                        var1.add(var22);
                     }
                  }
               }
            }

            ArrayDeque<double[]> var30 = var8 == null ? null : PLACED.get(var8);
            if (var30 != null && !var30.isEmpty()) {
               long var13 = (long)(var0.interestPropMinutes * (double)60000.0F);
               double var33 = var0.interestPropRange;
               synchronized(var30) {
                  var var36 = var30.iterator();

                  while(var36.hasNext()) {
                     double[] var19 = (double[])var36.next();
                     if (var6 - (long)var19[3] > var13) {
                        var36.remove();
                     } else {
                        double var39 = var19[0] - var3.x;
                        double var41 = var19[2] - var3.z;
                        if (!(var39 * var39 + var41 * var41 > var33 * var33) && !(Math.abs(var19[1] - var3.y) > (double)3.0F)) {
                           String var24 = "placed:" + (int)var19[0] + "," + (int)var19[1] + "," + (int)var19[2];
                           if (!recent(var5, var24, var6, var9)) {
                              GazeBrain.Cand var25 = point(var24, var19[0] + (double)0.5F, var19[1] + (double)0.5F, var19[2] + (double)0.5F, var33);
                              var25.chance = var0.interestPropChance;
                              var25.bonus = 0.45;
                              var25.holdMin = (double)2.0F;
                              var25.holdMax = (double)3.0F;
                              var1.add(var25);
                           }
                        }
                     }
                  }
               }
            }

            if (var0.interestNpcRange > (double)0.0F) {
               var var31 = var4.getResource(NPCPlugin.get().getNpcSpatialResource());
               if (var31 != null) {
                  List<Ref<EntityStore>> var32 = SpatialResource.getThreadLocalReferenceList();
                  var31.getSpatialStructure().collect(var3, var0.interestNpcRange, var32);

                  for(var var17 : new ArrayList<>(var32)) {
                     if (var17 != null && var17.isValid() && !var17.equals(var2) && var4.getComponent(var17, TownVillagerBinding.getComponentType()) == null && var4.getComponent(var17, TownsfolkCharacterBinding.getComponentType()) == null) {
                        TransformComponent var37 = (TransformComponent)var4.getComponent(var17, TransformComponent.getComponentType());
                        UUIDComponent var38 = (UUIDComponent)var4.getComponent(var17, UUIDComponent.getComponentType());
                        if (var37 != null && var38 != null && !recent(var5, var38.getUuid(), var6, var9) && Sight.sees(var2, var3, var17, var4, (double)220.0F)) {
                           double var40 = 0.8;

                           try {
                              var40 = (double)ModelComponent.getEyeHeight(var17, var4) * 0.9;
                           } catch (Throwable var27) {
                           }

                           Vector3d var42 = var37.getPosition();
                           GazeBrain.Cand var23 = new GazeBrain.Cand(var38.getUuid(), var42.x, var42.y + var40, var42.z, false, false);
                           var23.handle = var17;
                           var23.range = var0.interestNpcRange;
                           var23.chance = var0.interestNpcChance;
                           var23.bonus = 0.1;
                           var23.holdMin = (double)1.5F;
                           var23.holdMax = (double)2.0F;
                           var1.add(var23);
                        }
                     }
                  }
               }
            }
         } catch (Throwable var29) {
            if (!warned) {
               warned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] things that catch the eye (first problem shown; glances at players and villagers carry on): " + String.valueOf(var29));
            }
         }

      }
   }

   private static GazeBrain.Cand point(String var0, double var1, double var3, double var5, double var7) {
      GazeBrain.Cand var9 = new GazeBrain.Cand(var0, var1, var3, var5, false, false);
      var9.range = var7;
      return var9;
   }

   private static boolean recent(GazeBrain.Npc var0, Object var1, long var2, long var4) {
      Long var6 = (Long)var0.lastLooked.get(var1);
      return var6 != null && var2 - var6 < var4;
   }

   private static Shops shops(World var0, long var1) {
      Shops var3 = (Shops)SHOPS.get(var0);
      if (var3 != null && var1 - var3.at() < 10000L) {
         return var3;
      } else {
         ArrayList<double[]> var4 = new ArrayList<>();

         try {
            AetherhavenPlugin var5 = AetherhavenPlugin.get();
            ShopSpotRegistry var6 = var5 == null ? null : AetherhavenWorldRegistries.getOrCreateShopSpotRegistry(var0, var5);
            if (var6 != null) {
               for(ShopSpotRecord var8 : var6.allRecords()) {
                  if (var8 != null && var8.hasStock() && var8.getItemId() != null) {
                     Vector3i var9 = var8.getBlockPosition();
                     if (var9 != null) {
                        var4.add(new double[]{(double)var9.x + (double)0.5F, (double)var9.y, (double)var9.z + (double)0.5F, var8.getQuote() != null ? (double)1.0F : (double)0.0F});
                     }
                  }
               }
            }
         } catch (Throwable var10) {
         }

         var3 = new Shops(var1, var4);
         SHOPS.put(var0, var3);
         if (SHOPS.size() > 16) {
            SHOPS.keySet().removeIf((var1x) -> var1x != var0);
         }

         return var3;
      }
   }

   static int[] takePlaced(World var0, Vector3d var1, double var2, long var4, double var6) {
      var var8 = PLACED.get(var0);
      if (var8 != null && !var8.isEmpty()) {
         long var9 = (long)(var6 * (double)60000.0F);
         double[] var11 = null;
         double var12 = var2 * var2;
         synchronized(var8) {
            for(double[] var16 : var8) {
               if (var4 - (long)var16[3] <= var9) {
                  var var10000 = INSPECTED;
                  String var10001 = var0.getName();
                  if (!var10000.contains(var10001 + ":" + (int)var16[0] + "," + (int)var16[1] + "," + (int)var16[2])) {
                     double var17 = var16[0] + (double)0.5F - var1.x;
                     double var19 = var16[2] + (double)0.5F - var1.z;
                     double var21 = var17 * var17 + var19 * var19;
                     if (var21 <= var12 && Math.abs(var16[1] - var1.y) <= (double)2.0F) {
                        var12 = var21;
                        var11 = var16;
                     }
                  }
               }
            }
         }

         if (var11 == null) {
            return null;
         } else {
            if (INSPECTED.size() > 4096) {
               INSPECTED.clear();
            }

            var var25 = INSPECTED;
            String var26 = var0.getName();
            var25.add(var26 + ":" + (int)var11[0] + "," + (int)var11[1] + "," + (int)var11[2]);
            return new int[]{(int)var11[0], (int)var11[1], (int)var11[2]};
         }
      } else {
         return null;
      }
   }

   static void clearForTests() {
      SHOPS.clear();
      PLACED.clear();
   }

   private static boolean isNpc(Ref<EntityStore> var0, Store<EntityStore> var1) {
      return var1.getComponent(var0, NPCComponent.getComponentType()) != null;
   }

   private static record Shops(long at, List<double[]> spots) {
   }

   static final class PlaceWatch extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
      PlaceWatch() {
         super(PlaceBlockEvent.class);
      }

      @Nonnull
      public Query<EntityStore> getQuery() {
         return Archetype.<EntityStore>empty();
      }

      public void handle(int var1, @Nonnull ArchetypeChunk<EntityStore> var2, @Nonnull Store<EntityStore> var3, @Nonnull CommandBuffer<EntityStore> var4, @Nonnull PlaceBlockEvent var5) {
         try {
            if (var5.isCancelled() || !AetherhavenWalkPlugin.config().lookInterests) {
               return;
            }

            Vector3i var6 = var5.getTargetBlock();
            World var7 = ((EntityStore)var3.getExternalData()).getWorld();
            if (var6 == null || var7 == null) {
               return;
            }

            var var8 = Interests.PLACED.computeIfAbsent(var7, (var0) -> new ArrayDeque<>());
            long var9 = System.currentTimeMillis();
            synchronized(var8) {
               for(double[] var13 : var8) {
                  if (Math.abs(var13[0] - (double)var6.x) <= (double)1.0F && Math.abs(var13[2] - (double)var6.z) <= (double)1.0F && Math.abs(var13[1] - (double)var6.y) <= (double)2.0F) {
                     var13[3] = (double)var9;
                     return;
                  }
               }

               var8.addLast(new double[]{(double)var6.x, (double)var6.y, (double)var6.z, (double)var9});

               while(var8.size() > 96) {
                  var8.removeFirst();
               }
            }
         } catch (Throwable var16) {
         }

      }
   }
}
