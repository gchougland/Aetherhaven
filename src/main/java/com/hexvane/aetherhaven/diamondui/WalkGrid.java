package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.VillagerDoorUtil;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import org.joml.Vector3i;

final class WalkGrid implements Terrain {
   static final byte EMPTY = 0;
   static final byte DOOR = 1;
   static final byte GROUND = 2;
   static final byte BLOCK = 3;
   static final byte UNLOADED = 4;
   private static final byte FLUID = 16;
   private final World world;
   private final boolean avoidWater;
   private final Config cfg;
   private final HashMap<Long, Byte> cells = new HashMap<>();
   private final HashMap<Long, Double> tops = new HashMap<>();
   private final HashMap<Long, double[]> shapes = new HashMap<>();
   private final HashMap<Long, Boolean> roads = new HashMap<>();

   WalkGrid(World var1, Config var2) {
      this.world = var1;
      this.cfg = var2;
      this.avoidWater = var2.avoidWater;
   }

   static long key(int var0, int var1, int var2) {
      return (long)(var0 + 16777216) << 37 | (long)(var2 + 16777216) << 12 | (long)(var1 & 4095);
   }

   byte kind(int var1, int var2, int var3) {
      return (byte)(this.cell(var1, var2, var3) & 15);
   }

   boolean fluid(int var1, int var2, int var3) {
      return (this.cell(var1, var2, var3) & 16) != 0;
   }

   boolean loaded(int var1, int var2) {
      return ChunkSectionBlockUtil.worldChunkIfInMemory(this.world, var1, var2) != null;
   }

   private byte cell(int var1, int var2, int var3) {
      long var4 = key(var1, var2, var3);
      Byte var6 = (Byte)this.cells.get(var4);
      if (var6 == null) {
         var6 = this.classify(var1, var2, var3, var4);
         this.cells.put(var4, var6);
      }

      return var6;
   }

   private byte classify(int var1, int var2, int var3, long var4) {
      if (var2 < 0) {
         return 3;
      } else if (var2 >= 320) {
         return 0;
      } else if (ChunkSectionBlockUtil.worldChunkIfInMemory(this.world, var1, var3) == null) {
         return 4;
      } else {
         BlockType var6 = ChunkSectionBlockUtil.blockType(this.world, var1, var2, var3);
         boolean var7 = var6 == null || var6 == BlockType.EMPTY || var6.getMaterial() == BlockMaterial.Empty;
         byte var8;
         if (var7) {
            var8 = 0;
         } else if (var6.getDamageToEntities() > 0) {
            var8 = 3;
         } else {
            String var9 = String.valueOf(var6.getId()).toLowerCase(Locale.ROOT);
            if (var9.contains("door") && !var9.contains("trapdoor")) {
               var8 = 1;
            } else if (!var9.contains("gaia") && !var9.contains("statue")) {
               if (this.cfg.avoids(var6.getId(), categoriesOf(var6)) && this.shape(var6, ChunkSectionBlockUtil.rotationIndex(this.world, var1, var2, var3))[1] > 0.13) {
                  var8 = 3;
               } else {
                  double[] var10 = this.shape(var6, ChunkSectionBlockUtil.rotationIndex(this.world, var1, var2, var3));
                  double var11 = var10[1];
                  boolean var13 = var10[2] <= 0.02 && var10[3] >= 0.98 && var10[3] <= 1.02 && var10[2] >= -0.02 && var10[4] <= 0.02 && var10[5] >= 0.98 && var10[5] <= 1.02 && var10[4] >= -0.02;
                  boolean var14 = var10[2] <= 0.02 && var10[3] >= 0.98 && var10[4] <= 0.02 && var10[5] >= 0.98;
                  boolean var15 = var9.contains("stair") || var9.contains("roof") || var9.contains("ramp");
                  boolean var16 = var13 || var15 && var14;
                  double var17 = var11 * (double)8.0F;
                  if (!(var11 <= 0.13) && !(Math.abs(var17 - Math.rint(var17)) <= 0.16)) {
                     var16 = false;
                  }

                  boolean var19 = var11 >= 0.999;
                  if (var11 > 1.001) {
                     var16 = false;
                  }

                  boolean var20 = var6.getMaterial() == BlockMaterial.Solid;
                  if (!var16 || !(var11 > 0.05) || var19 && !var20) {
                     if (this.isEngineDoor(var1, var2, var3)) {
                        var8 = 1;
                     } else {
                        var8 = 3;
                     }
                  } else {
                     this.tops.put(var4, var11);
                     var8 = 2;
                  }
               }
            } else {
               var8 = 3;
            }
         }

         byte var21 = var8;
         if (this.avoidWater && var8 != 2 && var8 != 3 && this.fluidAt(var1, var2, var3)) {
            var21 = (byte)(var8 | 16);
         }

         return var21;
      }
   }

   private static String[] categoriesOf(BlockType var0) {
      try {
         Item var1 = var0.getItem();
         return var1 == null ? null : var1.getCategories();
      } catch (RuntimeException var2) {
         return null;
      }
   }

   private boolean isEngineDoor(int var1, int var2, int var3) {
      try {
         int var4 = ChunkSectionBlockUtil.filler(this.world, var1, var2, var3);
         Vector3i var5 = var4 == 0 ? new Vector3i(var1, var2, var3) : new Vector3i(var1 - FillerBlockUtil.unpackX(var4), var2 - FillerBlockUtil.unpackY(var4), var3 - FillerBlockUtil.unpackZ(var4));
         return VillagerDoorUtil.isDoorPrimaryBlock(this.world, var5);
      } catch (Throwable var6) {
         return false;
      }
   }

   public String describe(int var1, int var2, int var3) {
      try {
         byte var4 = this.cell(var1, var2, var3);
         int var5 = var4 & 15;
         String var6 = var5 == 4 ? "unloaded" : (var5 == 0 ? "air" : null);
         if (var6 == null) {
            BlockType var7 = ChunkSectionBlockUtil.blockType(this.world, var1, var2, var3);
            var6 = String.valueOf(var7 == null ? "?" : var7.getId());
         }

         String var10 = var5 == 2 ? "ground" : (var5 == 3 ? "obstacle" : (var5 == 1 ? "door" : (var5 == 0 ? "" : "")));
         Double var8 = (Double)this.tops.get(key(var1, var2, var3));
         return var6 + (var10.isEmpty() ? "" : "[" + var10 + (var8 != null ? " top=" + String.format("%.3f", var8) : "") + "]") + ((var4 & 16) != 0 ? "[water]" : "");
      } catch (Throwable var9) {
         return "?";
      }
   }

   private double[] shape(BlockType var1, int var2) {
      long var3 = (long)var1.getHitboxTypeIndex() << 12 | (long)(var2 & 4095);
      double[] var5 = (double[])this.shapes.get(var3);
      if (var5 != null) {
         return var5;
      } else {
         double[] var6 = new double[]{(double)0.0F, (double)1.0F, (double)0.0F, (double)1.0F, (double)0.0F, (double)1.0F};

         try {
            BlockBoundingBoxes var7 = (BlockBoundingBoxes)BlockBoundingBoxes.getAssetMap().getAsset(var1.getHitboxTypeIndex());
            if (var7 != null) {
               int var8 = var2 >= 0 ? var2 : 0;

               Box var9;
               try {
                  var9 = var7.get(var8).getBoundingBox();
               } catch (RuntimeException var11) {
                  var9 = var7.get(0).getBoundingBox();
               }

               var6 = new double[]{var9.min.y, var9.max.y, var9.min.x, var9.max.x, var9.min.z, var9.max.z};
            }
         } catch (RuntimeException var12) {
         }

         this.shapes.put(var3, var6);
         return var6;
      }
   }

   private boolean fluidAt(int var1, int var2, int var3) {
      ChunkStore var4 = this.world.getChunkStore();
      if (var4 == null) {
         return false;
      } else {
         var var5 = var4.getChunkSectionReferenceAtBlock(var1, var2, var3);
         if (var5 != null && var5.isValid()) {
            FluidSection var6 = (FluidSection)var4.getStore().getComponent(var5, FluidSection.getComponentType());
            return var6 != null && var6.getFluidId(var1, var2, var3) != 0;
         } else {
            return false;
         }
      }
   }

   private boolean free(int var1, int var2, int var3) {
      byte var4 = this.cell(var1, var2, var3);
      int var5 = var4 & 15;
      return (var5 == 0 || var5 == 1) && (var4 & 16) == 0;
   }

   private boolean roadBlock(int var1, int var2, int var3) {
      long var4 = key(var1, var2, var3);
      Boolean var6 = (Boolean)this.roads.get(var4);
      if (var6 == null) {
         boolean var7 = false;
         if (var2 >= 0 && var2 < 320 && ChunkSectionBlockUtil.worldChunkIfInMemory(this.world, var1, var3) != null) {
            BlockType var8 = ChunkSectionBlockUtil.blockType(this.world, var1, var2, var3);
            var7 = var8 != null && var8 != BlockType.EMPTY && this.cfg.isRoadBlock(var8.getId());
         }

         var6 = var7;
         this.roads.put(var4, var6);
      }

      return var6;
   }

   public double roadLateral(int var1, int var2, int var3) {
      if (!this.roadBlock(var1, var2 - 1, var3)) {
         return Double.NaN;
      } else {
         int var4 = 3;

         for(int var5 = 1; var5 <= 2 && var4 == 3; ++var5) {
            for(int var6 = -var5; var6 <= var5 && var4 == 3; ++var6) {
               for(int var7 = -var5; var7 <= var5; ++var7) {
                  if (Math.max(Math.abs(var6), Math.abs(var7)) == var5 && !this.roadBlock(var1 + var6, var2 - 1, var3 + var7) && !this.roadBlock(var1 + var6, var2, var3 + var7) && !this.roadBlock(var1 + var6, var2 - 2, var3 + var7)) {
                     var4 = var5;
                     break;
                  }
               }
            }
         }

         return var4 == 1 ? (double)0.5F : (var4 == 2 ? (double)0.25F : (double)0.0F);
      }
   }

   double groundElev(int var1, int var2, int var3) {
      Double var4 = (Double)this.tops.get(key(var1, var2 - 1, var3));
      return (double)(var2 - 1) + (var4 == null ? (double)1.0F : var4);
   }

   double[] obstacleSpan(int var1, int var2, int var3) {
      if (this.kind(var1, var2, var3) != 3) {
         return null;
      } else {
         try {
            BlockType var4 = ChunkSectionBlockUtil.blockType(this.world, var1, var2, var3);
            if (var4 == null) {
               return null;
            } else {
               double[] var5 = this.shape(var4, ChunkSectionBlockUtil.rotationIndex(this.world, var1, var2, var3));
               return new double[]{var5[0], var5[1]};
            }
         } catch (RuntimeException var6) {
            return null;
         }
      }
   }

   public ArrayList<Level> levels(int var1, int var2, int var3, int var4) {
      ArrayList<Level> var5 = new ArrayList<>(2);

      for(int var6 = var4; var6 >= var3; --var6) {
         if (this.free(var1, var6, var2) && this.free(var1, var6 + 1, var2) && this.kind(var1, var6 - 1, var2) == 2) {
            boolean var7 = this.kind(var1, var6, var2) == 1 || this.kind(var1, var6 + 1, var2) == 1;
            var5.add(new Level(var6, this.groundElev(var1, var6, var2), var7));
         }
      }

      return var5;
   }

   public boolean bodyFree(int var1, int var2, int var3) {
      return this.free(var1, var2, var3) && this.free(var1, var2 + 1, var3);
   }

   public boolean nearObstacle(int var1, int var2, int var3) {
      int[][] var4 = new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

      for(int[] var8 : var4) {
         int var9 = var1 + var8[0];
         int var10 = var3 + var8[1];
         byte var11 = this.kind(var9, var2, var10);
         byte var12 = this.kind(var9, var2 + 1, var10);
         if (var11 == 2 || var11 == 3 || var12 == 2 || var12 == 3) {
            return true;
         }
      }

      return false;
   }

   public boolean nearWater(int var1, int var2, int var3) {
      if (!this.avoidWater) {
         return false;
      } else {
         for(int var4 = -1; var4 <= 1; ++var4) {
            for(int var5 = -1; var5 <= 1; ++var5) {
               if ((var4 != 0 || var5 != 0) && (this.fluid(var1 + var4, var2, var3 + var5) || this.fluid(var1 + var4, var2 - 1, var3 + var5))) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   static final class Level {
      final int feetY;
      final double elev;
      final boolean door;

      Level(int var1, double var2, boolean var4) {
         this.feetY = var1;
         this.elev = var2;
         this.door = var4;
      }
   }
}
