package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonDocument;
import org.bson.BsonValue;

final class UpgradesPanel {
   static final double KY = 0.85;
   static final int GX = 112;
   static final int NODE_W = 140;
   static final int NODE_H = 104;
   static final int NODE_DIA_Y = 30;
   static final int CANVAS_W = 760;
   static final int BAND = 170;
   private static final Pattern INLINE = Pattern.compile("Anchor: \\(Left: (-?\\d+), Top: (-?\\d+), Width: (\\d+), Height: (\\d+)\\)");
   private static final Pattern BAND_SEL = Pattern.compile("^#Bands\\[\\d+\\]\\.Anchor$");
   private static final Pattern NODE = Pattern.compile("^#Nodes\\[\\d+\\]\\.Anchor$");
   private static final Pattern GOLD = Pattern.compile("^Available:\\s*(\\d+)\\s*gold$");

   private UpgradesPanel() {
   }

   static int x(double var0) {
      return (int)Math.round((double)112.0F + var0);
   }

   static int y(double var0) {
      return (int)Math.round(0.85 * var0);
   }

   static CustomUICommand[] rewrite(CustomUICommand[] var0) {
      UICommandBuilder var1 = new UICommandBuilder();
      HashSet<Integer> var2 = new HashSet<>();
      ArrayList<CustomUICommand> var3 = new ArrayList<>();
      ArrayList<Integer> var4 = new ArrayList<>();
      int var5 = 0;

      for(CustomUICommand var9 : var0) {
         if (var9 != null) {
            if (var9.type == CustomUICommandType.AppendInline && "#Canvas".equals(var9.selector) && var9.text != null && var9.text.startsWith("Group { Anchor: (Left:")) {
               Matcher var20 = INLINE.matcher(var9.text);
               if (var20.find() && Integer.parseInt(var20.group(4)) <= 2 && var2.contains(Integer.parseInt(var20.group(2)))) {
                  var9.text = "Group { Anchor: (Left: 0, Top: 0, Width: 0, Height: 0); }";
               } else {
                  var9.text = line(var9.text);
               }
            } else if (var9.type == CustomUICommandType.Set && var9.selector != null && var9.data != null) {
               String var10 = var9.selector;
               if (!var10.equals("#Summary.Text")) {
                  if (var10.equals("#Canvas.Anchor")) {
                     BsonDocument var23 = doc(var9.data);
                     if (var23 != null) {
                        int var26 = intOf(var23, "Height", 1100);
                        var5 = y((double)var26) + 20;
                        var9.data = anchorData(0, 0, 760, var5);
                     }
                  } else if (BAND_SEL.matcher(var10).matches()) {
                     BsonDocument var22 = doc(var9.data);
                     if (var22 != null) {
                        int var25 = intOf(var22, "Top", 0);
                        var2.add(var25 + 15);
                        var3.add(var9);
                        var4.add(y((double)var25));
                     }
                  } else if (var10.startsWith("#Nodes[") && var10.endsWith(" #State.Text")) {
                     var1.set(var10.substring(0, var10.length() - " #State.Text".length()) + " #AfOn.Visible", "UNLOCKED".equals(string(var9.data)));
                  } else if (NODE.matcher(var10).matches()) {
                     BsonDocument var21 = doc(var9.data);
                     if (var21 != null) {
                        int var24 = intOf(var21, "Left", 0);
                        int var27 = intOf(var21, "Top", 0);
                        int var28 = intOf(var21, "Width", 174);
                        int var29 = intOf(var21, "Height", 112);
                        var9.data = anchorData(x((double)var24 + (double)var28 / (double)2.0F) - 70, y((double)var27), 140, 104);
                     }
                  }
               } else {
                  String var11 = string(var9.data);
                  if (var11 != null) {
                     String[] var12 = var11.split("\\s+\\|\\s+");
                     StringBuilder var13 = new StringBuilder();

                     for(int var14 = 1; var14 < var12.length; ++var14) {
                        String var15 = var12[var14].trim();
                        Matcher var16 = GOLD.matcher(var15);
                        if (var16.matches()) {
                           var15 = String.format(Locale.ROOT, "%,d gold available", Long.parseLong(var16.group(1)));
                        }

                        var13.append(var14 > 1 ? "   ·   " : "").append(var15);
                     }

                     var1.set("#AfUpName.Text", var12[0].trim());
                     var9.data = ManagementStyle.textFor(var10, var13.toString());
                  }
               }
            }
         }
      }

      for(int var17 = 0; var17 < var3.size(); ++var17) {
         int var18 = (Integer)var4.get(var17);
         int var19 = var17 + 1 < var3.size() ? (Integer)var4.get(var17 + 1) : Math.max(var18 + y((double)170.0F), var5);
         ((CustomUICommand)var3.get(var17)).data = anchorData(0, var18, 760, Math.max(30, var19 - var18));
      }

      return var1.getCommands();
   }

   static String line(String var0) {
      Matcher var1 = INLINE.matcher(var0);
      if (!var1.find()) {
         return var0;
      } else {
         int var2 = Integer.parseInt(var1.group(1));
         int var3 = Integer.parseInt(var1.group(2));
         int var4 = Integer.parseInt(var1.group(3));
         int var5 = Integer.parseInt(var1.group(4));
         int var6 = x((double)var2);
         int var7 = y((double)var3);
         int var9 = var5 <= 2 ? 2 : Math.max(2, (int)Math.round(0.85 * (double)var5));
         return var0.substring(0, var1.start()) + "Anchor: (Left: " + var6 + ", Top: " + var7 + ", Width: " + var4 + ", Height: " + var9 + ")" + var0.substring(var1.end());
      }
   }

   static String anchorData(int var0, int var1, int var2, int var3) {
      Anchor var4 = new Anchor();
      var4.setLeft(Value.of(var0));
      var4.setTop(Value.of(var1));
      var4.setWidth(Value.of(var2));
      var4.setHeight(Value.of(var3));
      UICommandBuilder var5 = new UICommandBuilder();
      var5.setObject("#X.Anchor", var4);
      return var5.getCommands()[0].data;
   }

   private static BsonDocument doc(String var0) {
      try {
         BsonValue var1 = BsonDocument.parse(var0).get("0");
         return var1 != null && var1.isDocument() ? var1.asDocument() : null;
      } catch (Throwable var2) {
         return null;
      }
   }

   private static int intOf(BsonDocument var0, String var1, int var2) {
      BsonValue var3 = var0.get(var1);
      return var3 != null && var3.isNumber() ? var3.asNumber().intValue() : var2;
   }

   private static String string(String var0) {
      try {
         BsonValue var1 = BsonDocument.parse(var0).get("0");
         return var1 != null && var1.isString() ? var1.asString().getValue() : null;
      } catch (Throwable var2) {
         return null;
      }
   }
}
