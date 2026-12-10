package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.ActiveAnimationsUpdate;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.protocol.ComponentUpdate;
import com.hypixel.hytale.protocol.EntityUpdate;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.TransformUpdate;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.protocol.packets.entities.PlayAnimation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class MoveEmote {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String WAVE_SET = "AetherWalk_Wave";
   static final String LIFE = "Aetherhaven_Life_Actions";
   static final String LIFE_MOVING = "AetherWalk_Life_Moving";
   static final long MOVING_MS = 400L;
   static final double STEP = 0.02;
   private static final Map<Integer, double[]> SEEN = new ConcurrentHashMap<>();
   private static volatile boolean broken;
   private static volatile int logged;

   private MoveEmote() {
   }

   static boolean moving(int var0, long var1) {
      double[] var3 = (double[])SEEN.get(var0);
      return var3 != null && var1 - (long)var3[2] < 400L;
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (broken) {
         return false;
      } else {
         try {
            long var2 = System.currentTimeMillis();
            if (var1 instanceof EntityUpdates) {
               EntityUpdates var4 = (EntityUpdates)var1;
               if (var4.updates != null) {
                  for(EntityUpdate var9 : var4.updates) {
                     if (var9 != null && var9.updates != null) {
                        for(int var10 = 0; var10 < var9.updates.length; ++var10) {
                           ComponentUpdate var11 = var9.updates[var10];
                           if (var11 instanceof TransformUpdate) {
                              TransformUpdate var12 = (TransformUpdate)var11;
                              if (var12.transform != null && var12.transform.position != null) {
                                 Position var17 = var12.transform.position;
                                 double[] var18 = (double[])SEEN.get(var9.networkId);
                                 if (var18 == null) {
                                    SEEN.put(var9.networkId, new double[]{var17.x, var17.z, (double)0.0F});
                                 } else if (Math.abs(var17.x - var18[0]) > 0.02 || Math.abs(var17.z - var18[1]) > 0.02) {
                                    var18[0] = var17.x;
                                    var18[1] = var17.z;
                                    var18[2] = (double)var2;
                                 }
                                 continue;
                              }
                           }

                           if (var11 instanceof ActiveAnimationsUpdate) {
                              ActiveAnimationsUpdate var13 = (ActiveAnimationsUpdate)var11;
                              if (var13.activeAnimations != null) {
                                 int var14 = AnimationSlot.Status.ordinal();
                                 if (var13.activeAnimations.length > var14 && "Wave".equals(var13.activeAnimations[var14]) && (moving(var9.networkId, var2) || WaveFace.HUMANS.contains(var9.networkId))) {
                                    String[] var15 = (String[])var13.activeAnimations.clone();
                                    var15[var14] = null;
                                    var9.updates[var10] = new ActiveAnimationsUpdate(var15);
                                 }
                              }
                           }
                        }
                     }
                  }

                  if (SEEN.size() > 20000) {
                     SEEN.clear();
                  }

                  return false;
               }
            }

            if (var1 instanceof PlayAnimation) {
               PlayAnimation var5 = (PlayAnimation)var1;
               if (var5.slot == AnimationSlot.Status && "Wave".equals(var5.animationId) && var5.itemAnimationsId == null && (moving(var5.entityId, var2) || WaveFace.HUMANS.contains(var5.entityId))) {
                  var5.slot = AnimationSlot.Action;
                  var5.itemAnimationsId = "AetherWalk_Wave";
                  if (logged++ < 5) {
                     ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] a villager waves with its arms only, head and eyes free (entity " + var5.entityId + ")");
                  }
               } else if (var5.slot == AnimationSlot.Action && "Aetherhaven_Life_Actions".equals(var5.itemAnimationsId)) {
                  var5.itemAnimationsId = "AetherWalk_Life_Moving";
               }
            }
         } catch (Throwable var16) {
            broken = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] walking waves switched off: " + String.valueOf(var16));
         }

         return false;
      }
   }
}
