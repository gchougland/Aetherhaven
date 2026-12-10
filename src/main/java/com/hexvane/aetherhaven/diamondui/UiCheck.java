package com.hexvane.aetherhaven.diamondui;

import java.util.ArrayList;
import java.util.List;

final class UiCheck {
   private static final String ROOT = "Common/UI/Custom/";

   private UiCheck() {
   }

   static List<String> files() {
      ArrayList<String> var0 = new ArrayList<>(ManagementStyle.uiFiles());
      var0.addAll(FestivalScreens.hudFiles());
      var0.add("Aetherhaven/FestivalGiftWindow_Walk.ui");

      for(String var4 : TownScreens.JOURNAL_FILES) {
         var0.add("Aetherhaven/" + var4 + "_Walk.ui");
      }

      return var0;
   }

   static List<String> missing() {
      ArrayList<String> var0 = new ArrayList<>();
      ClassLoader var1 = UiCheck.class.getClassLoader();

      for(String var3 : files()) {
         if (var1.getResource("Common/UI/Custom/" + var3) == null) {
            var0.add(var3);
         }
      }

      return var0;
   }

   static String report() {
      var var0 = missing();
      int var1 = files().size();
      return var0.isEmpty() ? "[Aetherfolk] ui check: all " + var1 + " screen files are in the mod." : "[Aetherfolk] ui check: " + var0.size() + " of " + var1 + " screen files are MISSING: " + String.join(", ", var0);
   }
}
