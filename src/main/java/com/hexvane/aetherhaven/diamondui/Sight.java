package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.role.support.PositionCache;
import com.hypixel.hytale.server.npc.util.NPCPhysicsMath;
import org.joml.Vector3d;

final class Sight {
   static final double FRONT = (double)180.0F;
   static final double GLANCE = (double)220.0F;
   static final double NEAR = (double)3.0F;

   private Sight() {
   }

   static boolean sees(Ref<EntityStore> var0, Vector3d var1, Ref<EntityStore> var2, Store<EntityStore> var3, double var4) {
      try {
         if (var0 != null && var2 != null && var0.isValid() && var2.isValid()) {
            TransformComponent var6 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
            if (var6 != null && var6.getPosition() != null) {
               Vector3d var7 = var6.getPosition();
               if (var4 < (double)360.0F) {
                  HeadRotation var9 = (HeadRotation)var3.getComponent(var0, HeadRotation.getComponentType());
                  float var8;
                  if (var9 != null && var9.getRotation() != null) {
                     var8 = var9.getRotation().yaw();
                  } else {
                     TransformComponent var10 = (TransformComponent)var3.getComponent(var0, TransformComponent.getComponentType());
                     if (var10 == null || var10.getRotation() == null) {
                        return true;
                     }

                     var8 = var10.getRotation().yaw();
                  }

                  if (!NPCPhysicsMath.inViewSector(var1.x, var1.z, var8, (float)Math.toRadians(var4), var7.x, var7.z)) {
                     return false;
                  }
               }

               double var14 = var7.x - var1.x;
               double var15 = var7.z - var1.z;
               if (var14 * var14 + var15 * var15 <= (double)9.0F) {
                  return true;
               } else {
                  PositionCache var12 = PositionCache.get(var0, var3);
                  return var12 == null || var12.hasLineOfSight(var0, var2, var3);
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } catch (Throwable var13) {
         return true;
      }
   }
}
