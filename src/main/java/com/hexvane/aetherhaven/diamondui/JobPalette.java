package com.hexvane.aetherhaven.diamondui;

import java.util.HashMap;
import java.util.Map;

final class JobPalette {
   static final String[][] ROWS = new String[][]{{"smelting", "smelt", "SMELT", "#d02a10"}, {"blacksmithing", "smith", "SMITH", "#eca84a"}, {"armorCrafting", "armor", "ARMOR", "#5f8fe0"}, {"ranching", "ranch", "RANCH", "#9a6232"}, {"farming", "farm", "FARM", "#6cc46c"}, {"mycology", "fungi", "FUNGI", "#d0587e"}, {"berries", "berry", "BERRY", "#9a3fa0"}, {"mining", "mine", "MINE", "#5f7fa0"}, {"building", "build", "BUILD", "#ffe04a"}, {"blockWorkshop", "blocks", "BLOCKS", "#8a7a6a"}, {"alchemy", "alchemy", "ALCHEMY", "#a77ce8"}, {"cultivation", "herbs", "HERBS", "#3fbf8f"}, {"crafting", "craft", "CRAFT", "#2fa4f0"}, {"leatherworking", "leather", "LEATHER", "#a8502a"}, {"salvaging", "salvage", "SALVAGE", "#7a8a32"}, {"cooking", "cook", "COOK", "#ff9060"}, {"jewelry", "jewelry", "JEWELRY", "#33d0e8"}, {"logistics", "haul", "HAUL", "#4a6fd0"}, {"commerce", "shop", "SHOP", "#e09a10"}};
   private static final Map<String, String[]> BY_ID = new HashMap<>();
   private static final Map<String, String[]> BY_KEY = new HashMap<>();

   private JobPalette() {
   }

   static String keyOfWorkType(String var0) {
      String[] var1 = var0 == null ? null : (String[])BY_ID.get(var0);
      return var1 == null ? null : var1[1];
   }

   static String word(String var0) {
      String[] var1 = var0 == null ? null : (String[])BY_KEY.get(var0);
      return var1 == null ? "" : var1[2];
   }

   static String colour(String var0) {
      String[] var1 = var0 == null ? null : (String[])BY_KEY.get(var0);
      return var1 == null ? "#d6b46a" : var1[3];
   }

   static String shade(String var0, double var1) {
      int var3 = Integer.parseInt(var0.substring(1, 3), 16);
      int var4 = Integer.parseInt(var0.substring(3, 5), 16);
      int var5 = Integer.parseInt(var0.substring(5, 7), 16);
      if (var1 <= (double)1.0F) {
         var3 = (int)Math.round((double)var3 * var1);
         var4 = (int)Math.round((double)var4 * var1);
         var5 = (int)Math.round((double)var5 * var1);
      } else {
         double var6 = var1 - (double)1.0F;
         var3 = (int)Math.round((double)var3 + (double)(255 - var3) * var6);
         var4 = (int)Math.round((double)var4 + (double)(255 - var4) * var6);
         var5 = (int)Math.round((double)var5 + (double)(255 - var5) * var6);
      }

      return String.format("#%02x%02x%02x", var3, var4, var5);
   }

   static {
      for(String[] var3 : ROWS) {
         BY_ID.put(var3[0], var3);
         BY_KEY.put(var3[1], var3);
      }

   }
}
