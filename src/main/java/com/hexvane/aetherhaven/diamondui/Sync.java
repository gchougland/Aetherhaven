package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.ComponentUpdate;
import com.hypixel.hytale.protocol.ComponentUpdateType;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.EntityUpdate;
import com.hypixel.hytale.protocol.ModelTransform;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.TransformUpdate;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class Sync {
   private static final Map<UUID, Map<Integer, Riders>> BY_VIEWER = new ConcurrentHashMap<>();
   private static final long STALE_MS = 1500L;
   private static volatile boolean broken;

   private Sync() {
   }

   static void put(UUID var0, int var1, int[] var2, boolean[] var3, double[] var4) {
      if (var0 != null && var1 >= 0 && var2 != null && var3 != null && var4 != null) {
         int var5 = 0;

         for(int var6 = 0; var6 < var2.length && var6 < var3.length && var6 < var4.length; ++var6) {
            if (var3[var6]) {
               ++var5;
            }
         }

         if (var5 == 0) {
            drop(var0, var1);
         } else {
            int[] var10 = new int[var5];
            double[] var7 = new double[var5];
            int var8 = 0;

            for(int var9 = 0; var9 < var2.length && var9 < var3.length && var9 < var4.length; ++var9) {
               if (var3[var9]) {
                  var10[var8] = var2[var9];
                  var7[var8] = var4[var9];
                  ++var8;
               }
            }

            BY_VIEWER.computeIfAbsent(var0, (var0x) -> new ConcurrentHashMap<>()).put(var1, new Riders(var10, var7, System.currentTimeMillis()));
         }
      }
   }

   static void drop(UUID var0, int var1) {
      var var2 = var0 == null ? null : BY_VIEWER.get(var0);
      if (var2 != null) {
         var2.remove(var1);
         if (var2.isEmpty()) {
            BY_VIEWER.remove(var0, var2);
         }
      }

   }

   static void forget(UUID var0) {
      if (var0 != null) {
         BY_VIEWER.remove(var0);
      }

   }

   static int size() {
      int var0 = 0;

      for(var var2 : BY_VIEWER.values()) {
         var0 += var2.size();
      }

      return var0;
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (!broken && var1 instanceof EntityUpdates var2) {
         if (var2.updates != null && var0 != null) {
            var var3 = BY_VIEWER.get(var0.getUuid());
            if (var3 != null && !var3.isEmpty()) {
               try {
                  long var20 = System.currentTimeMillis();
                  ArrayList<EntityUpdate> var6 = null;

                  for(EntityUpdate var10 : var2.updates) {
                     if (var10 != null && var10.updates != null) {
                        Riders var11 = var3.get(var10.networkId);
                        if (var11 != null && var20 - var11.at() <= 1500L) {
                           Position var12 = null;

                           for(ComponentUpdate var16 : var10.updates) {
                              if (var16 instanceof TransformUpdate) {
                                 TransformUpdate var17 = (TransformUpdate)var16;
                                 if (var17.transform != null && var17.transform.position != null) {
                                    var12 = var17.transform.position;
                                    break;
                                 }
                              }
                           }

                           if (var12 != null) {
                              if (var6 == null) {
                                 var6 = new ArrayList<>();
                              }

                              for(int var23 = 0; var23 < var11.ids().length; ++var23) {
                                 ModelTransform var24 = new ModelTransform(new Position(var12.x, var12.y + var11.ys()[var23], var12.z), new Direction(0.0F, 0.0F, 0.0F), new Direction(0.0F, 0.0F, 0.0F));
                                 var6.add(new EntityUpdate(var11.ids()[var23], (ComponentUpdateType[])null, new ComponentUpdate[]{new TransformUpdate(var24)}));
                              }
                           }
                        }
                     }
                  }

                  if (var6 != null) {
                     EntityUpdate[] var21 = new EntityUpdate[var2.updates.length + var6.size()];
                     System.arraycopy(var2.updates, 0, var21, 0, var2.updates.length);

                     for(int var22 = 0; var22 < var6.size(); ++var22) {
                        var21[var2.updates.length + var22] = (EntityUpdate)var6.get(var22);
                     }

                     var2.updates = var21;
                  }
               } catch (Throwable var19) {
                  Throwable var4 = var19;
                  broken = true;

                  try {
                     ((HytaleLogger.Api)HytaleLogger.forEnclosingClass().atWarning()).log("[Aetherfolk] bubble sync switched off: " + String.valueOf(var4));
                  } catch (Throwable var18) {
                  }
               }

               return false;
            }

            return false;
         }
      }

      return false;
   }

   private static record Riders(int[] ids, double[] ys, long at) {
   }
}
