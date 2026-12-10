package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.ToIntFunction;

final class GazeBrain {
   static final int NONE = 0;
   static final int PENDING = 1;
   static final int HOLD = 2;
   static final int RELEASE = 3;

   static double curiosityFor(long var0) {
      Random var2 = new Random(var0 * -7046029254386353131L + 12345L);
      return 0.8 + 0.2 * var2.nextDouble();
   }

   static double wrap(double var0) {
      while(var0 > Math.PI) {
         var0 -= (Math.PI * 2D);
      }

      while(var0 < -Math.PI) {
         var0 += (Math.PI * 2D);
      }

      return var0;
   }

   static boolean inView(double var0, double var2, double var4, double var6) {
      if (var4 <= (double)2.0F) {
         return true;
      } else {
         return Math.abs(wrap(var2 - var0)) <= Math.toRadians(var6) / (double)2.0F;
      }
   }

   private static double between(Random var0, double var1, double var3) {
      return var3 <= var1 ? var1 : var1 + var0.nextDouble() * (var3 - var1);
   }

   static boolean step(Npc var0, double var1, double var3, double var5, double var7, List<Cand> var9, long var10, Random var12, Config var13, ToIntFunction<Object> var14, boolean var15) {
      return step(var0, var1, var3, var5, var7, var9, var10, var12, var13, var14, var15, (double)1.0F);
   }

   static boolean step(Npc var0, double var1, double var3, double var5, double var7, List<Cand> var9, long var10, Random var12, Config var13, ToIntFunction<Object> var14, boolean var15, double var16) {
      var var29 = var0.rolled.entrySet().iterator();

      while(var29.hasNext()) {
         Map.Entry var30 = (Map.Entry)var29.next();
         boolean var31 = false;

         for(Cand var33 : var9) {
            if (var33.id.equals(var30.getKey())) {
               var31 = true;
               break;
            }
         }

         if (var31) {
            ((long[])var30.getValue())[1] = var10;
         } else if (var10 - ((long[])var30.getValue())[1] > 6000L) {
            var29.remove();
         }
      }

      if (var0.lastLooked.size() > 64) {
         var0.lastLooked.values().removeIf((var3x) -> var10 - var3x > (long)(var13.lookForgetSeconds * (double)1000.0F));
      }

      if (var0.phase != 1 && var0.phase != 2) {
         if (var0.phase == 3) {
            return true;
         } else if (var15 && var10 >= var0.cooldownUntil) {
            Cand var45 = null;
            double var47 = (double)0.0F;

            for(Cand var53 : var9) {
               double var26 = var53.x - var1;
               double var24 = var53.z - var5;
               double var22 = Math.sqrt(var26 * var26 + var24 * var24);
               double var20;
               if (!(var22 > (var20 = rangeOf(var53, var13))) && !(Math.abs(var53.y - var3) > (double)4.0F) && inView(var7, GazeBrain.PhysicsHeading.of(var26, var24), var22, var13.lookFov)) {
                  long[] var56 = (long[])var0.rolled.get(var53.id);
                  if (var56 != null && var10 - var56[2] > (long)(var13.lookRerollSeconds * (double)1000.0F)) {
                     var56 = null;
                  }

                  if (var56 == null) {
                     if (var14.applyAsInt(var53.id) >= var13.lookMaxPerTarget) {
                        continue;
                     }

                     double var54 = (double)1.0F - Math.min((double)1.0F, var22 / var20);
                     double var58 = (var53.chance >= (double)0.0F ? var53.chance : (var53.player ? var13.lookChance : var13.lookNpcChance)) * var0.curiosity * ((double)0.75F + (double)0.25F * var54) * var16;
                     if (var13.lookTest) {
                        var58 = (double)1.0F;
                     }

                     if (var53.salient) {
                        var58 = Math.min((double)1.0F, var58 * 2.2);
                     }

                     Long var37;
                     if ((var37 = (Long)var0.lastLooked.get(var53.id)) != null && var10 - var37 < (long)(var13.lookForgetSeconds * (double)1000.0F) && !var13.lookTest) {
                        var58 *= 0.12;
                     }

                     var56 = new long[]{var12.nextDouble() < var58 ? 1L : 0L, var10, var10};
                     var0.rolled.put(var53.id, var56);
                  }

                  if (var56[0] == 1L) {
                     double var57 = (double)1.0F - var22 / var20;
                     double var39 = !Double.isNaN(var53.bonus) ? var53.bonus : (var53.player ? 0.3 : (double)0.0F);
                     double var55 = var57 + var39;
                     if (var55 > var47) {
                        var47 = var55;
                        var45 = var53;
                     }
                  }
               }
            }

            if (var45 == null) {
               return false;
            } else {
               ((long[])var0.rolled.get((var45).id))[0] = 0L;
               var0.target = (var45).id;
               var0.targetHandle = (var45).handle;
               var0.targetPlayer = (var45).player;
               var0.tx = (var45).x;
               var0.ty = (var45).y;
               var0.tz = (var45).z;
               var0.phase = 1;
               double var52 = (var45).x - var1;
               double var44 = (var45).z - var5;
               double var43 = Math.sqrt(var52 * var52 + var44 * var44);
               double var42 = rangeOf(var45, var13);
               double var41 = (double)1.0F - Math.min((double)1.0F, var43 / var42);
               var0.startAt = var10 + (long)(between(var12, (double)0.25F, 0.9) * (double)1000.0F);
               double var18 = (var45).holdMin > (double)0.0F ? between(var12, (var45).holdMin, Math.max((var45).holdMin, (var45).holdMax)) : between(var12, var13.lookHoldMin, var13.lookHoldMax);
               var0.endAt = var0.startAt + (long)(var18 * (double)1000.0F);
               return true;
            }
         } else {
            return false;
         }
      } else {
         Cand var28 = null;

         for(Cand var49 : var9) {
            if (var49.id.equals(var0.target)) {
               var28 = var49;
               break;
            }
         }

         boolean var46 = var15 && var28 != null;
         if (var46) {
            double var50 = (var28).x - var1;
            double var34 = (var28).z - var5;
            double var36 = Math.sqrt(var50 * var50 + var34 * var34);
            double var38 = rangeOf(var28, var13) * 1.15;
            var46 = var36 <= var38 && Math.abs((var28).y - var3) <= (double)5.0F;
            var0.tx = (var28).x;
            var0.ty = (var28).y;
            var0.tz = (var28).z;
         }

         if (var46 && var0.phase == 1 && var10 >= var0.startAt) {
            var0.phase = 2;
         }

         if (var46 && var0.phase == 2 && var10 >= var0.endAt) {
            var46 = false;
         }

         if (!var46) {
            var0.lastLooked.put(var0.target, var10);
            var0.phase = 3;
            var0.cooldownUntil = var10 + (long)(between(var12, var13.lookCooldownMin, var13.lookCooldownMax) * (double)1000.0F);
         }

         return true;
      }
   }

   static double rangeOf(Cand var0, Config var1) {
      return var0.range > (double)0.0F ? var0.range : (var0.player ? var1.lookRange : var1.lookNpcRange);
   }

   static void finished(Npc var0) {
      var0.phase = 0;
      var0.target = null;
      var0.headInit = false;
   }

   static List<Cand> list() {
      return new ArrayList<>();
   }

   static final class Npc {
      final double curiosity;
      int phase = 0;
      Object target;
      Ref<EntityStore> targetHandle;
      boolean targetPlayer;
      double tx;
      double ty;
      double tz;
      long startAt;
      long endAt;
      long cooldownUntil;
      final Map<Object, Long> lastLooked = new HashMap<>();
      final Map<Object, long[]> rolled = new HashMap<>();
      long nextCheck;
      boolean headInit;
      double headYaw;
      double headPitch;
      int eyeX;
      int eyeY;
      boolean eyesOn;
      long eyeChangedAt;
      Boolean eyesSupported;

      Npc(double var1) {
         this.curiosity = var1;
      }
   }

   static final class Cand {
      final Object id;
      final double x;
      final double y;
      final double z;
      final boolean player;
      final boolean salient;
      Ref<EntityStore> handle;
      double range;
      double chance = (double)-1.0F;
      double bonus = Double.NaN;
      double holdMin;
      double holdMax;

      Cand(Object var1, double var2, double var4, double var6, boolean var8, boolean var9) {
         this.id = var1;
         this.x = var2;
         this.y = var4;
         this.z = var6;
         this.player = var8;
         this.salient = var9;
      }
   }

   static final class PhysicsHeading {
      static double of(double var0, double var2) {
         return Math.atan2(-var0, -var2);
      }
   }
}
