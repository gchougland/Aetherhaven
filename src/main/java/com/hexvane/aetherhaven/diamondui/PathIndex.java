package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.pathtool.PathCommitRecord;
import com.hexvane.aetherhaven.pathtool.PathNavPoint;
import com.hexvane.aetherhaven.pathtool.PathToolRegistry;
import java.util.HashMap;

final class PathIndex implements PathLookup {
   private final HashMap<Long, float[]> tiles = new HashMap<>();
   final long revision;

   private PathIndex(long var1) {
      this.revision = var1;
   }

   static PathIndex build(PathToolRegistry var0) {
      PathIndex var1 = new PathIndex(var0.revisionHash());

      for(Object var4 : var0.all()) {
         PathCommitRecord var5 = (PathCommitRecord)var4;
         if (var5 != null && var5.includeInTownsfolkGraph() && var5.navNodes != null && var5.navNodes.size() >= 2) {
            double var6 = Math.max((double)1.0F, (double)var5.pathWidthBlocks * (double)0.5F);
            int var8 = (int)Math.ceil(var6) + 1;

            for(int var9 = 0; var9 + 1 < var5.navNodes.size(); ++var9) {
               PathNavPoint var10 = (PathNavPoint)var5.navNodes.get(var9);
               PathNavPoint var11 = (PathNavPoint)var5.navNodes.get(var9 + 1);
               double var12 = Math.hypot(var11.x - var10.x, var11.z - var10.z);
               int var14 = Math.max(1, (int)Math.ceil(var12 / (double)0.5F));

               for(int var15 = 0; var15 <= var14; ++var15) {
                  double var16 = (double)var15 / (double)var14;
                  double var18 = var10.x + (var11.x - var10.x) * var16;
                  double var20 = var10.y + (var11.y - var10.y) * var16;
                  double var22 = var10.z + (var11.z - var10.z) * var16;
                  int var24 = (int)Math.floor(var18);
                  int var25 = (int)Math.floor(var22);

                  for(int var26 = -var8; var26 <= var8; ++var26) {
                     for(int var27 = -var8; var27 <= var8; ++var27) {
                        double var28 = (double)(var24 + var26) + (double)0.5F - var18;
                        double var30 = (double)(var25 + var27) + (double)0.5F - var22;
                        double var32 = var28 * var28 + var30 * var30;
                        if (var32 <= (var6 + 0.4) * (var6 + 0.4)) {
                           float var34 = (float)Math.min((double)1.0F, Math.sqrt(var32) / (var6 + 0.4));
                           long var35 = col(var24 + var26, var25 + var27);
                           float[] var37 = (float[])var1.tiles.get(var35);
                           if (var37 == null || var34 < var37[1]) {
                              var1.tiles.put(var35, new float[]{(float)var20, var34});
                           }
                        }
                     }
                  }
               }
            }
         }
      }

      return var1;
   }

   private static long col(int var0, int var1) {
      return (long)var0 << 32 ^ (long)var1 & 4294967295L;
   }

   public double lateral(int var1, int var2, double var3) {
      float[] var5 = (float[])this.tiles.get(col(var1, var2));
      return var5 != null && Math.abs((double)var5[0] - var3) <= 1.8 ? (double)var5[1] : Double.NaN;
   }

   int size() {
      return this.tiles.size();
   }

   public float[] tile(int var1, int var2) {
      return (float[])this.tiles.get(col(var1, var2));
   }

   public boolean hasRoads() {
      return !this.tiles.isEmpty();
   }
}
