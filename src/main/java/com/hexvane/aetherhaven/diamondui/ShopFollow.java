package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.VillagerBlockUtil;
import com.hexvane.aetherhaven.shopspot.ShopClerkState;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class ShopFollow extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long CHECK_MS = 300L;
   private static final long MOVE_GAP_MS = 1500L;
   private static final long LEAVE_MS = 4000L;
   private static final Map<Ref<EntityStore>, Follow> BY_CLERK = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, Long> BACKOFF = new ConcurrentHashMap<>();
   private boolean warned;
   private int logged;
   private int sweep;

   static boolean clerk(Ref<EntityStore> var0) {
      return !BY_CLERK.isEmpty() && BY_CLERK.containsKey(var0);
   }

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(ShopClerkState.getComponentType(), NPCComponent.getComponentType(), TransformComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      var var7 = var3.getReferenceTo(var2);

      try {
         if ((++this.sweep & 1023) == 0) {
            BY_CLERK.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            BACKOFF.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
         }

         ShopClerkState var8 = (ShopClerkState)var3.getComponent(var2, ShopClerkState.getComponentType());
         Follow var9 = (Follow)BY_CLERK.get(var7);
         if (!var6.shopFollow || !Switches.npcs() || var8 == null || !var8.active || var8.approach == null) {
            if (var9 != null) {
               if (var9.away) {
                  BACKOFF.put(var7, System.currentTimeMillis() + 30000L);
                  if (var6.lookDebug) {
                     ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] shop clerk work was stopped while following; that clerk stays on their spot for 30 s");
                  }
               }

               if (var8 != null && var9.away && var9.home != null) {
                  var8.approach = new Vector3d(var9.home);
                  var8.beganAt = System.currentTimeMillis();
               }

               BY_CLERK.remove(var7);
            }

            return;
         }

         long var10 = System.currentTimeMillis();
         if (var9 == null) {
            var9 = new Follow();
            var9.home = new Vector3d(var8.approach);
            BY_CLERK.put(var7, var9);
         }

         if (var10 < var9.nextCheck) {
            return;
         }

         var9.nextCheck = var10 + 300L;
         if (!var9.away) {
            var9.home = new Vector3d(var8.approach);
         }

         if (!var8.attending && !var9.away) {
            return;
         }

         World var12 = ((EntityStore)var4.getExternalData()).getWorld();
         var var13 = customer(var6, var4, var9.home);
         Long var14 = (Long)BACKOFF.get(var7);
         if (var14 != null && var10 < var14) {
            var13 = null;
         }

         if (var13 != null) {
            var9.playerSeenAt = var10;
            LookFocus.set(var7, var13, var10 + 300L + 300L);
            TransformComponent var15 = (TransformComponent)var4.getComponent(var13, TransformComponent.getComponentType());
            Vector3d var16 = var15 != null && var12 != null ? spotNear(var6, var12, var9.home, var15.getPosition()) : null;
            if (var16 != null && var16.distanceSquared(var8.approach) > (double)1.0F && var10 - var9.movedAt >= 1500L) {
               move(var8, var16, var10);
               var9.movedAt = var10;
               var9.away = var16.distanceSquared(var9.home) > 0.04;
               if (var6.lookDebug && this.logged++ < 30) {
                  HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                  double var10001 = (double)Math.round(Math.sqrt(var16.distanceSquared(var9.home)) * (double)10.0F);
                  var10000.log("[Aetherfolk] shop clerk steps along the counter toward a customer (" + var10001 / (double)10.0F + " blocks from their spot)");
               }
            }
         } else if (var9.away && var10 - var9.playerSeenAt >= 4000L) {
            move(var8, var9.home, var10);
            var9.away = false;
            var9.movedAt = var10;
         }
      } catch (Throwable var17) {
         if (!this.warned) {
            this.warned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] shop clerk follow problem (first shown; clerks keep to their spot): " + String.valueOf(var17));
         }
      }

   }

   private static void move(ShopClerkState var0, Vector3d var1, long var2) {
      var0.approach = new Vector3d(var1);
      var0.entrance = null;
      var0.beganAt = var2;
   }

   private static Ref<EntityStore> customer(Config var0, Store<EntityStore> var1, Vector3d var2) {
      SpatialResource<Ref<EntityStore>, EntityStore> var3 = var1.getResource(EntityModule.get().getPlayerSpatialResourceType());
      if (var3 == null) {
         return null;
      } else {
         List<Ref<EntityStore>> var4 = SpatialResource.getThreadLocalReferenceList();
         var3.getSpatialStructure().collect(var2, var0.shopFollowRange, var4);
         Ref<EntityStore> var5 = null;
         double var6 = Double.MAX_VALUE;

         for(var var9 : var4) {
            TransformComponent var10 = var9 != null && var9.isValid() ? (TransformComponent)var1.getComponent(var9, TransformComponent.getComponentType()) : null;
            if (var10 != null && !(Math.abs(var10.getPosition().y - var2.y) > (double)2.5F)) {
               double var11 = var10.getPosition().distanceSquared(var2);
               if (var11 < var6) {
                  var6 = var11;
                  var5 = var9;
               }
            }
         }

         return var5;
      }
   }

   private static Vector3d spotNear(Config var0, World var1, Vector3d var2, Vector3d var3) {
      double var4 = var3.x - var2.x;
      double var6 = var3.z - var2.z;
      double var8 = Math.sqrt(var4 * var4 + var6 * var6);
      if (var8 < 0.01) {
         return var2;
      } else {
         double var10 = Math.max((double)0.0F, Math.min(var0.shopFollowMax, var8 - var0.shopFollowKeep));
         if (var10 < (double)0.75F) {
            return var2;
         } else {
            double var12 = var4 / var8;
            double var14 = var6 / var8;
            int var16 = (int)Math.floor(var2.y + 0.01);
            Vector3d var17 = var2;

            for(double var18 = 0.4; var18 <= var10 + 0.001; var18 += 0.4) {
               double var20 = var2.x + var12 * var18;
               double var22 = var2.z + var14 * var18;
               int var24 = (int)Math.floor(var20);
               int var25 = (int)Math.floor(var22);
               if (!VillagerBlockUtil.isNpcStandColumn(var1, var24, var16, var25)) {
                  break;
               }

               double var26 = VillagerBlockUtil.resolveFeetYForStandCell(var1, var24, var16, var25);
               if (Math.abs(var26 - var2.y) > 0.6) {
                  break;
               }

               Vector3d var28 = new Vector3d((double)var24 + (double)0.5F, var26, (double)var25 + (double)0.5F);
               if (!clear(var1, var28)) {
                  break;
               }

               var17 = var28;
            }

            return var17;
         }
      }
   }

   private static boolean clear(World var0, Vector3d var1) {
      int var2 = (int)Math.floor(var1.x);
      int var3 = (int)Math.floor(var1.y);
      int var4 = (int)Math.floor(var1.z);

      for(int var5 = var3; var5 <= var3 + 1; ++var5) {
         if (VillagerBlockUtil.isNpcStandColumn(var0, var2, var5, var4) && Math.abs(VillagerBlockUtil.resolveFeetYForStandCell(var0, var2, var5, var4) - var1.y) < 0.1) {
            return true;
         }
      }

      return false;
   }

   static void restoreAll(Store<EntityStore> var0) {
      for(var var2 : BY_CLERK.entrySet()) {
         try {
            var var3 = var2.getKey();
            if (var3 != null && var3.isValid() && var3.getStore() == var0 && ((Follow)var2.getValue()).away) {
               ShopClerkState var4 = (ShopClerkState)var0.getComponent(var3, ShopClerkState.getComponentType());
               if (var4 != null) {
                  var4.approach = new Vector3d(((Follow)var2.getValue()).home);
               }
            }
         } catch (Throwable var5) {
         }
      }

   }

   private static final class Follow {
      Vector3d home;
      boolean away;
      long nextCheck;
      long movedAt;
      long playerSeenAt;
   }
}
