package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotFootprintRecord;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class Zones {
   final List<int[]> own = new ArrayList<>();
   final List<int[]> foreign = new ArrayList<>();

   static Zones build(World var0, UUID var1, double var2, double var4, double var6, double var8, double var10, double var12) {
      Zones var14 = new Zones();

      try {
         AetherhavenPlugin var15 = AetherhavenPlugin.get();
         if (var15 == null || var0 == null || var1 == null) {
            return var14;
         }

         TownManager var16 = AetherhavenWorldRegistries.getOrCreateTownManager(var0, var15);
         TownRecord var17 = var16 == null ? null : var16.getTown(var1);
         if (var17 == null || var17.getPlotInstances() == null) {
            return var14;
         }

         for(PlotInstance var19 : var17.getPlotInstances()) {
            PlotFootprintRecord var20 = var19.toFootprint();
            if (var20 != null) {
               int[] var21 = new int[]{var20.getMinX(), var20.getMinY(), var20.getMinZ(), var20.getMaxX(), var20.getMaxY(), var20.getMaxZ()};
               if (!holds(var21, var8, var10, var12) && !holds(var21, var2, var4, var6)) {
                  var14.foreign.add(var21);
               } else {
                  var14.own.add(var21);
               }
            }
         }
      } catch (Throwable var22) {
      }

      return var14;
   }

   private static boolean holds(int[] var0, double var1, double var3, double var5) {
      int var7 = (int)Math.floor(var1);
      int var8 = (int)Math.floor(var3);
      int var9 = (int)Math.floor(var5);
      return var7 >= var0[0] - 1 && var7 <= var0[3] + 1 && var9 >= var0[2] - 1 && var9 <= var0[5] + 1 && var8 >= var0[1] - 3 && var8 <= var0[4] + 3;
   }
}
