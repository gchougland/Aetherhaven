package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonDocument;
import org.bson.BsonValue;

final class BackpackPanel {
   static final int SLOT = 58;
   static final int TOP = 28;
   static final int HOTBAR_GAP = 24;
   static final int FILL_WIDTH = 180;
   static final int PANEL_HEIGHT = 488;
   private static final Pattern SLOTS = Pattern.compile("(\\d+)\\s*/\\s*(\\d+)\\s+slots");
   private static final String SEP = "   |   ";

   private BackpackPanel() {
   }

   static CustomUICommand[] rewrite(CustomPage var0) {
      if (var0.commands == null) {
         return null;
      } else {
         UICommandBuilder var1 = new UICommandBuilder();
         int var2 = 0;

         for(CustomUICommand var6 : var0.commands) {
            if (var6 != null) {
               if (var6.type == CustomUICommandType.Append && var6.selector != null && var6.text != null) {
                  if (var6.selector.equals("#PlayerItems")) {
                     ++var2;
                  } else if (var6.selector.equals("#NativeBackpackItems") && var6.text.trim().equals("Aetherhaven/WarehouseGridRow.ui")) {
                     var6.text = "Aetherhaven/BackpackNativeRow_Walk.ui";
                  }
               } else if (var6.type == CustomUICommandType.Set && "#Summary.Text".equals(var6.selector) && var6.data != null) {
                  String var7 = string(var6.data);
                  if (var7 != null) {
                     Matcher var8 = SLOTS.matcher(var7);
                     if (var7.contains("   |   ")) {
                        String[] var9 = var7.split(Pattern.quote("   |   "));
                        StringBuilder var10 = new StringBuilder();

                        for(int var11 = 1; var11 < var9.length; ++var11) {
                           var10.append(var11 > 1 ? "   ·   " : "").append(var9[var11].trim());
                        }

                        var6.data = ManagementStyle.textFor(var6.selector, var10.toString());
                     }

                     if (var8.find()) {
                        int var15 = Integer.parseInt(var8.group(1));
                        int var16 = Math.max(1, Integer.parseInt(var8.group(2)));
                        var1.set("#AfFillTrack.Visible", true);
                        var1.setObject("#AfFill.Anchor", anchor(0, 0, Math.round(180.0F * Math.min(1.0F, (float)var15 / (float)var16)), 6));
                     } else {
                        var1.set("#AfFillTrack.Visible", false);
                     }
                  }
               }
            }
         }

         if (var2 > 0) {
            int var12 = var2 - 1;
            Anchor var13 = new Anchor();
            var13.setHeight(Value.of(58));
            var13.setTop(Value.of(24));
            var1.setObject("#PlayerItems[" + var12 + "].Anchor", var13);
            var1.setObject("#AfHotbarLbl.Anchor", anchor(0, 28 + var12 * 58 + 6, 200, 14));
            int var14 = 28 + var2 * 58 + 24 + 20;
            var1.setObject("#NativeBackpackPanel.Anchor", anchor(0, var14, 522, Math.max(80, 488 - var14)));
         }

         return var1.getCommands();
      }
   }

   private static Anchor anchor(int var0, int var1, int var2, int var3) {
      Anchor var4 = new Anchor();
      var4.setLeft(Value.of(var0));
      var4.setTop(Value.of(var1));
      var4.setWidth(Value.of(var2));
      var4.setHeight(Value.of(var3));
      return var4;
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
