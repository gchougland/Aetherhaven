package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonDocument;
import org.bson.BsonValue;

final class CharterPanel {
   static final int[][] AT = new int[][]{{207, 6}, {387, 6}, {57, 202}, {217, 202}, {377, 202}, {537, 202}};
   private static final Pattern NODE = Pattern.compile("^#Nodes\\[(\\d)\\](.*)$");
   private static final Pattern LEVEL = Pattern.compile("Town Level (\\d+)");

   private CharterPanel() {
   }

   static CustomUICommand[] rewrite(CustomUICommand[] var0) {
      UICommandBuilder var1 = new UICommandBuilder();
      String[] var2 = new String[6];
      CustomUICommand[] var3 = new CustomUICommand[6];
      CustomUICommand var4 = null;
      int var5 = -1;

      for(CustomUICommand var9 : var0) {
         if (var9 != null) {
            if (var9.type == CustomUICommandType.AppendInline && "#Canvas".equals(var9.selector) && var9.text != null && !var9.text.contains("#Nodes")) {
               var9.text = "Group { Anchor: (Left: 0, Top: 0, Width: 0, Height: 0); }";
            } else if (var9.type == CustomUICommandType.Set && var9.selector != null && var9.data != null) {
               if (var9.selector.equals("#Summary.Text")) {
                  var4 = var9;
               } else if (var9.selector.equals("#DetailState.Text")) {
                  String var10 = string(var9.data);
                  if (var10 != null && var10.startsWith("ANOTHER")) {
                     var9.data = ManagementStyle.textFor(var9.selector, "NOT CHOSEN");
                  }
               } else {
                  Matcher var21 = NODE.matcher(var9.selector);
                  if (var21.matches()) {
                     int var11 = Integer.parseInt(var21.group(1));
                     if (var11 < 6) {
                        switch (var21.group(2)) {
                           case ".Anchor":
                              var9.data = UpgradesPanel.anchorData(AT[var11][0], AT[var11][1], 140, 104);
                              break;
                           case " #State.Text":
                              var2[var11] = string(var9.data);
                              var3[var11] = var9;
                              break;
                           case " #Selected.Visible":
                              if (var9.data.contains("true")) {
                                 var5 = var11;
                              }
                        }
                     }
                  }
               }
            }
         }
      }

      int var14 = 0;

      for(int var15 = 0; var15 < 2; ++var15) {
         int var17 = var15 == 0 ? 0 : 2;
         int var19 = var15 == 0 ? 2 : 6;
         boolean var22 = false;

         for(int var24 = var17; var24 < var19; ++var24) {
            var22 |= "ADOPTED".equals(var2[var24]);
         }

         if (var22) {
            ++var14;
         }

         for(int var25 = var17; var25 < var19; ++var25) {
            if (var3[var25] != null) {
               boolean var26 = var22 && !"ADOPTED".equals(var2[var25]);
               if (var26) {
                  var3[var25].data = ManagementStyle.textFor(var3[var25].selector, "NOT CHOSEN");
               }

               var1.set("#Nodes[" + var25 + "] #AfLockIco.Visible", !var26);
               var1.set("#Nodes[" + var25 + "] #AfOn.Visible", "ADOPTED".equals(var2[var25]));
            }
         }
      }

      if (var4 != null) {
         String var16 = string(var4.data);
         if (var16 != null) {
            String[] var18 = var16.split("\\s+\\|\\s+");
            Matcher var20 = LEVEL.matcher(var16);
            int var23 = var20.find() ? Integer.parseInt(var20.group(1)) : 0;
            var1.set("#AfTownName.Text", var18[0].trim());
            String var10002 = var23 > 0 ? "Town Level " + var23 + "   ·   " : "";
            var4.data = ManagementStyle.textFor(var4.selector, var10002 + var14 + " of 2 tiers chosen");
            tier(var1, 1, var23 >= 3, "Town Level 3");
            tier(var1, 2, var23 >= 5, "Town Level 5");
         }
      }

      if (var5 >= 0) {
         var1.set("#AfDetailTier.Text", var5 < 2 ? "Tax policy   ·   Tier I" : "Specialization   ·   Tier II");
      }

      return var1.getCommands();
   }

   private static void tier(UICommandBuilder var0, int var1, boolean var2, String var3) {
      var0.set("#AfT" + var1 + "On.Visible", var2);
      var0.set("#AfT" + var1 + "Tick.Visible", var2);
      var0.set("#AfT" + var1 + "Lock.Visible", !var2);
      var0.set("#AfT" + var1 + "Req.Text", var2 ? var3 + " reached" : "Requires " + var3);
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
