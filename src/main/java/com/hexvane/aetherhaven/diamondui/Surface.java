package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

final class Surface {
   static final byte GROUND = 0;
   static final byte SLAB = 1;
   static final byte STAIR = 2;
   private static final String[] SHAPE_WORDS = new String[]{"slab", "slabs", "stair", "stairs", "half", "step", "steps", "quarter", "corner", "inner", "outer", "top", "bottom", "vertical", "edge", "ramp", "state", "definitions", "definition"};
   private static final Map<World, Surface> BY_WORLD = new WeakHashMap<>();
   private final World world;
   private final HashMap<Long, Info> cells = new HashMap<>();
   private final Set<String> roadMaterials = ConcurrentHashMap.newKeySet();
   private final HashMap<String, Info> byId = new HashMap<>();
   private static final Info NONE = new Info((byte)0, "");
   private final HashMap<Long, Boolean> open = new HashMap<>();
   private static final String[] BUILT = new String[]{"brick", "bricks", "plank", "planks", "tile", "tiles", "cobble", "cobblestone", "paver", "pavers", "paving", "pavement", "flagstone", "flagstones", "polished", "smooth", "cut", "chiseled", "board", "boards", "deck", "path", "pathway", "road"};
   private static final String[] NATURAL = new String[]{"soil", "grass", "dirt", "mud", "sand", "snow", "clay", "moss", "mossy", "leaves", "leaf", "hay", "farmland", "tilled", "peat", "ash", "fern", "flowers", "turf", "loam"};

   private Surface(World var1) {
      this.world = var1;
   }

   static synchronized Surface of(World var0) {
      return var0 == null ? null : (Surface)BY_WORLD.computeIfAbsent(var0, Surface::new);
   }

   synchronized Info under(int var1, int var2, int var3) {
      if (this.cells.size() > 300000) {
         this.cells.clear();
      }

      long var4 = WalkGrid.key(var1, var2, var3);
      Info var6 = (Info)this.cells.get(var4);
      if (var6 == null) {
         var6 = this.read(var1, var2 - 1, var3);
         this.cells.put(var4, var6);
      }

      return var6;
   }

   private Info read(int var1, int var2, int var3) {
      try {
         if (var2 >= 0 && var2 < 320 && ChunkSectionBlockUtil.worldChunkIfInMemory(this.world, var1, var3) != null) {
            BlockType var4 = ChunkSectionBlockUtil.blockType(this.world, var1, var2, var3);
            if (var4 != null && var4 != BlockType.EMPTY && var4.getId() != null) {
               String var5 = var4.getId();
               Info var6 = (Info)this.byId.get(var5);
               if (var6 == null) {
                  var6 = classify(var5);
                  this.byId.put(var5, var6);
               }

               return var6;
            } else {
               return NONE;
            }
         } else {
            return NONE;
         }
      } catch (RuntimeException var7) {
         return NONE;
      }
   }

   static Info classify(String var0) {
      String var1 = var0.toLowerCase(Locale.ROOT);
      int var2 = var1.indexOf(42);
      if (var2 >= 0) {
         var1 = var1.substring(var2 + 1);
      }

      String[] var3 = var1.split("[^a-z0-9]+");
      byte var4 = 0;
      StringBuilder var5 = new StringBuilder();

      for(String var9 : var3) {
         if (!var9.isEmpty()) {
            if (!var9.equals("stair") && !var9.equals("stairs")) {
               if (!var9.equals("slab") && !var9.equals("slabs") && !var9.equals("half")) {
                  boolean var10 = false;

                  for(String var14 : SHAPE_WORDS) {
                     if (var14.equals(var9)) {
                        var10 = true;
                        break;
                     }
                  }

                  if (!var10) {
                     if (var5.length() > 0) {
                        var5.append('_');
                     }

                     var5.append(var9);
                  }
               } else if (var4 == 0) {
                  var4 = 1;
               }
            } else {
               var4 = 2;
            }
         }
      }

      return new Info(var4, var5.toString());
   }

   synchronized boolean openBelow(int var1, int var2, int var3) {
      long var4 = WalkGrid.key(var1, var2, var3);
      Boolean var6 = (Boolean)this.open.get(var4);
      if (var6 == null) {
         if (this.open.size() > 200000) {
            this.open.clear();
         }

         var6 = this.emptyOrFluid(var1, var2 - 2, var3) && this.emptyOrFluid(var1, var2 - 3, var3);
         this.open.put(var4, var6);
      }

      return var6;
   }

   private boolean emptyOrFluid(int var1, int var2, int var3) {
      try {
         if (var2 >= 0 && var2 < 320 && ChunkSectionBlockUtil.worldChunkIfInMemory(this.world, var1, var3) != null) {
            BlockType var4 = ChunkSectionBlockUtil.blockType(this.world, var1, var2, var3);
            if (var4 != null && var4 != BlockType.EMPTY && var4.getId() != null) {
               String var5 = var4.getId().toLowerCase(Locale.ROOT);
               return var5.contains("water") || var5.contains("fluid") || var5.equals("air");
            } else {
               return true;
            }
         } else {
            return false;
         }
      } catch (RuntimeException var6) {
         return false;
      }
   }

   boolean stairsAt(int var1, int var2, int var3) {
      if (this.under(var1, var2, var3).shape == 2) {
         return true;
      } else {
         for(int[] var7 : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (this.under(var1 + var7[0], var2 + 1, var3 + var7[1]).shape == 2 || this.under(var1 + var7[0], var2, var3 + var7[1]).shape == 2) {
               return true;
            }
         }

         return false;
      }
   }

   void learn(int var1, int var2, int var3) {
      Info var4 = this.under(var1, var2, var3);
      if (var4.built) {
         this.roadMaterials.add(var4.material);
      }

   }

   static boolean natural(String var0) {
      for(String var4 : var0.split("_")) {
         for(String var8 : NATURAL) {
            if (var8.equals(var4)) {
               return true;
            }
         }
      }

      return false;
   }

   static boolean built(String var0) {
      for(String var4 : var0.split("_")) {
         for(String var8 : BUILT) {
            if (var8.equals(var4)) {
               return true;
            }
         }
      }

      return false;
   }

   boolean roadMaterial(Info var1) {
      return !var1.material.isEmpty() && this.roadMaterials.contains(var1.material);
   }

   static final class Info {
      final byte shape;
      final String material;
      final boolean natural;
      final boolean built;

      Info(byte var1, String var2) {
         this.shape = var1;
         this.material = var2;
         this.built = !var2.isEmpty() && Surface.built(var2);
         this.natural = !this.built && !var2.isEmpty() && Surface.natural(var2);
      }
   }
}
