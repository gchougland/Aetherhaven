package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.DoubleFunction;

final class NameFont {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final int SLOTS = 28;
   private static final double TRACKING = 0.6;
   private static volatile boolean loaded;
   private static double size = (double)20.0F;
   private static double cell = (double)25.0F;
   private static double pad = (double)2.0F;
   private static final Map<Integer, Double> ADV = new HashMap<>();
   private static final Map<Long, Double> KERN = new HashMap<>();

   private NameFont() {
   }

   private static synchronized void load() {
      if (!loaded) {
         try {
            InputStream var0 = NameFont.class.getResourceAsStream("/aetherwalk_name_font.properties");

            try {
               Properties var1 = new Properties();
               if (var0 != null) {
                  var1.load(var0);
               }

               for(String var3 : var1.stringPropertyNames()) {
                  String var4 = var1.getProperty(var3).trim();
                  if (var3.equals("size")) {
                     size = Double.parseDouble(var4);
                  } else if (var3.equals("cell")) {
                     cell = Double.parseDouble(var4);
                  } else if (var3.equals("pad")) {
                     pad = Double.parseDouble(var4);
                  } else if (var3.startsWith("adv.")) {
                     ADV.put(Integer.parseInt(var3.substring(4), 16), Double.parseDouble(var4));
                  } else if (var3.startsWith("kern.")) {
                     KERN.put(Long.parseLong(var3.substring(5, 9), 16) << 16 | Long.parseLong(var3.substring(9, 13), 16), Double.parseDouble(var4));
                  }
               }
            } catch (Throwable var6) {
               if (var0 != null) {
                  try {
                     var0.close();
                  } catch (Throwable var5) {
                     var6.addSuppressed(var5);
                  }
               }

               throw var6;
            }

            if (var0 != null) {
               var0.close();
            }
         } catch (Throwable var7) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] name font not loaded (names keep the game's font): " + String.valueOf(var7));
         }

         loaded = true;
      }
   }

   static boolean supports(String var0) {
      if (var0 != null && !var0.isBlank()) {
         try {
            if (!"cinzel".equalsIgnoreCase(AetherhavenWalkPlugin.config().dialogueNameFont)) {
               return false;
            }
         } catch (Throwable var2) {
         }

         return fits(var0);
      } else {
         return false;
      }
   }

   static boolean enabled() {
      try {
         return "cinzel".equalsIgnoreCase(AetherhavenWalkPlugin.config().dialogueNameFont);
      } catch (Throwable var1) {
         return true;
      }
   }

   static boolean fits(String var0) {
      return fits(var0, 28);
   }

   static boolean fits(String var0, int var1) {
      if (var0 != null && !var0.isBlank()) {
         if (!loaded) {
            load();
         }

         int var2 = 0;

         for(int var3 = 0; var3 < var0.length(); ++var3) {
            char var4 = var0.charAt(var3);
            if (!ADV.containsKey(Integer.valueOf(var4))) {
               return false;
            }

            if (var4 != ' ') {
               ++var2;
            }
         }

         return var2 > 0 && var2 <= var1;
      } else {
         return false;
      }
   }

   static Line layout(String var0, double var1, double var3) {
      if (!loaded) {
         load();
      }

      double var5 = (double)0.0F;
      ArrayList<double[]> var7 = new ArrayList<>();
      int var8 = -1;

      for(int var9 = 0; var9 < var0.length(); ++var9) {
         char var10 = var0.charAt(var9);
         double var11 = (Double)ADV.getOrDefault(Integer.valueOf(var10), size * (double)0.5F);
         if (var8 >= 0) {
            // letter spacing: 0.6, wider inside quest titles (DiamondHudShadow.tracking)
            var5 += (Double)KERN.getOrDefault((long)var8 << 16 | (long)var10, (double)0.0F) + DiamondHudShadow.tracking(var8, var10);
         }

         if (var10 != ' ') {
            var7.add(new double[]{(double)var10, var5 - pad, var11 + (double)2.0F * pad});
         }

         var5 += var11;
         var8 = var10;
      }

      double var14 = var1 / size;
      if (var3 > (double)0.0F && (var5 + (double)2.0F * pad) * var14 > var3) {
         var14 = var3 / (var5 + (double)2.0F * pad);
      }

      ArrayList<Glyph> var15 = new ArrayList<>();

      for(double[] var13 : var7) {
         var15.add(new Glyph((int)var13[0], (var13[1] + pad) * var14, var13[2] * var14));
      }

      return new Line(var15, (var5 + (double)2.0F * pad) * var14, cell * var14);
   }

   static double measure(String var0, double var1) {
      return layout(var0, var1, (double)0.0F).width();
   }

   private static PatchStyle picture(int var0, String var1) {
      PatchStyle var2 = new PatchStyle(Value.of(String.format("Aetherhaven/AetherWalk/NameGlyph_%04x.png", var0)));
      return var1 == null ? var2 : var2.setColor(Value.of(var1));
   }

   static void show(UICommandBuilder var0, String var1, String var2, String var3, double var4, double var6, int var8, String var9) {
      show(var0, var1, var2, var3, var4, var6, var8, 0, var9);
   }

   static void show(UICommandBuilder var0, String var1, String var2, String var3, double var4, double var6, int var8, int var9, String var10) {
      show(var0, var1, var2, var3, var4, var6, var8, var9, var10, (double)0.0F, (DoubleFunction<String>)null);
   }

   static void show(UICommandBuilder var0, String var1, String var2, String var3, double var4, double var6, int var8, int var9, String var10, double var11, DoubleFunction<String> var13) {
      show(var0, var1, var2, var3, var4, var6, var8, var9, var10, var11, var13, 28);
   }

   static void show(UICommandBuilder var0, String var1, String var2, String var3, double var4, double var6, int var8, int var9, String var10, double var11, DoubleFunction<String> var13, int var14) {
      Line var15 = layout(var3, var4, var6);
      int var16 = (int)Math.round(((double)var8 - var15.height()) / (double)2.0F) + var9;
      int var17 = (int)Math.round(var15.height());
      int var18 = 0;

      for(Glyph var20 : var15.glyphs()) {
         if (var18 >= var14) {
            break;
         }

         String var21 = var1 + " #" + var2 + var18;
         Anchor var22 = new Anchor();
         var22.setLeft(Value.of((int)Math.round(var20.left())));
         var22.setTop(Value.of(var16));
         var22.setWidth(Value.of(Math.max(1, (int)Math.round(var20.width()))));
         var22.setHeight(Value.of(var17));
         var0.setObject(var21 + ".Anchor", var22);
         String var23 = var13 == null ? var10 : (String)var13.apply(var11 + var20.left() + var20.width() / (double)2.0F);
         var0.setObject(var21 + ".Background", picture(var20.ch(), var23));
         var0.set(var21 + ".Visible", true);
         ++var18;
      }

      while(var18 < var14) {
         var0.set(var1 + " #" + var2 + var18 + ".Visible", false);
         ++var18;
      }

      Anchor var24 = new Anchor();
      var24.setWidth(Value.of((int)Math.ceil(var15.width())));
      var24.setHeight(Value.of(var8));
      var0.setObject(var1 + ".Anchor", var24);
   }

   static void tint(UICommandBuilder var0, String var1, String var2, String var3, String var4) {
      int var5 = 0;

      for(int var6 = 0; var6 < var3.length() && var5 < 28; ++var6) {
         char var7 = var3.charAt(var6);
         if (var7 != ' ') {
            var0.setObject(var1 + " #" + var2 + var5 + ".Background", picture(var7, var4));
            ++var5;
         }
      }

   }

   static record Glyph(int ch, double left, double width) {
   }

   static record Line(List<Glyph> glyphs, double width, double height) {
   }
}
