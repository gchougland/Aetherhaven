package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ToolHuds {
   static final String ROW = "ToolHudHotkeyRow";
   static final String MODIFIER_ROW = "ToolHudModifierHotkeyRow";
   static final String ALSO_ROWS = "#AlsoRows";
   static final String[] ALSO_HUDS = new String[]{"AetherhavenWorkplaceTool", "AetherhavenPathTool", "AetherhavenPatrolWand"};
   private static final Pattern KEY_LABEL = Pattern.compile("^(#\\w+)\\[(\\d+)\\] #KeyLabel\\.Text(?:Spans)?$");
   private static final Pattern DESC_LABEL = Pattern.compile("^(#\\w+)\\[(\\d+)\\] #DescLabel\\.Text(?:Spans)?$");
   static final String[][] PLAIN = new String[][]{{"pathTool.hud.move.primary", "Pick a point, then aim at the ground to move it"}, {"pathTool.hud.move.secondary", "Aim at the ground to drop a point, or at a point to delete it"}, {"pathTool.hud.move.q", "Done shaping? The next mode bends it (Rotate)"}, {"pathTool.hud.rotate.primary", "Pick the point you want to bend"}, {"pathTool.hud.rotate.secondary", "Aim at the ground to drop a point, or at a point to delete it"}, {"pathTool.hud.rotate.f", "Turn the picked point to bend the path"}, {"pathTool.hud.rotate.q", "Looks right? The next mode lays it down (Place)"}, {"pathTool.hud.place.primary", "Pick a point to change it"}, {"pathTool.hud.place.secondary", "Aim at the ground to drop a point, or at a point to delete it"}, {"pathTool.hud.place.f", "Place the path on the ground now"}, {"pathTool.hud.place.q", "Go on to the extras: Remove, Restyle and more"}, {"pathTool.hud.move.e", "Change how wide the path is"}, {"pathTool.hud.rotate.e", "Change how wide the path is"}, {"pathTool.hud.place.e", "Change how wide the path is"}, {"pathTool.hud.move.r", "Pick a path style"}, {"pathTool.hud.rotate.r", "Pick a path style"}, {"pathTool.hud.place.r", "Pick a path style"}, {"pathTool.hud.remove.primary", "Pick a path you have placed"}, {"pathTool.hud.remove.f", "Delete the picked path"}, {"pathTool.hud.restyle.primary", "Pick a path you have placed"}, {"pathTool.hud.restyle.f", "Choose a new style for it"}, {"pathTool.hud.modeJump", "Jump straight to any mode"}, {"pathTool.hudDescTranslate", "Drop points on the ground to draw your path. You need at least two."}, {"pathTool.hudDescRotate", "Optional: bend the curve at a point."}, {"pathTool.hudDescCommit", "Lay the path on the ground when you are happy with it."}, {"pathTool.hudDescRemove", "Pick a path you placed to delete it."}, {"pathTool.hudDescRestyle", "Pick a path you placed to give it a different look."}, {"patrolWand.hud.build.primary", "Pick a point on a saved route"}, {"patrolWand.hud.build.r", "Loop the route, or walk it back and forth"}, {"patrolWand.hud.build.e", "Start a new route"}, {"patrolWand.hud.build.q", "Next mode: Assign guard"}, {"patrolWand.hud.assign.primary", "Pick a point of the route you want"}, {"patrolWand.hud.assign.f", "Choose which guard walks this route"}, {"patrolWand.hud.assign.e", "Clear the guard from this route"}, {"patrolWand.hud.assign.q", "Next mode: Remove"}, {"patrolWand.hud.remove.primary", "Pick a point of the route you want"}, {"patrolWand.hud.remove.f", "Delete the picked route"}, {"patrolWand.hud.remove.q", "Next mode: Build route"}, {"patrolWand.hudDescBuild", "Click points along the route your guards will walk, then name and save it."}, {"patrolWand.hudDescAssign", "Pick a saved route, then choose a guard for it."}, {"patrolWand.hudDescRemove", "Pick a saved route to delete it."}};
   static final String[][] PLAIN_RAW = new String[][]{{"Hold to build", "Hold while aiming at a green cube"}, {"Find building work", "Fire a block to find where building is needed"}, {"Choose corner or workplace", "Aim at the ground to mark a corner, or at a workplace to pick it"}, {"Cancel selection", "Clear your corners or selection"}, {"Change mode", "Switch to the next mode"}, {"Choose mode", "Open the mode menu to pick a mode"}};

   private ToolHuds() {
   }

   static boolean cancels(String var0) {
      if (var0 == null) {
         return false;
      } else {
         String var1 = hay(var0);
         return var1.contains("cancel selection") || var1.contains("clear your corners");
      }
   }

   static boolean alsoHud(String var0) {
      for(String var4 : ALSO_HUDS) {
         if (var4.equals(var0)) {
            return true;
         }
      }

      return false;
   }

   private static String hay(String var0) {
      if (var0 == null) {
         return "";
      } else {
         String var1 = ManagementStyle.text(var0, (String)null);
         return (var0 + " " + (var1 == null ? "" : var1)).toLowerCase(Locale.ROOT);
      }
   }

   static String role(String var0) {
      String var1 = hay(var0);
      if (!var1.contains("patrolwand.ability4") && !var1.contains("rtsflag.ability4") && !var1.contains("generic.cancel") && !var1.contains("\"reset\"") && !var1.contains("stop guards") && !var1.contains("\"cancel\"") && !var1.contains("release guards")) {
         if (!var1.contains("pathtool.ability4") && !var1.contains("width or save")) {
            if (!var1.contains("plotcreator.ability4") && !var1.contains("\"continue\"")) {
               boolean var2 = !var1.contains("generic") && (var1.contains(".ability1") || var1.contains("pathtool.pick") || var1.contains("buildingstaff.pick") || var1.contains("plotcreator.pick") || var1.contains("buildingstaff.use"));
               return !var2 && !var1.contains("next mode") && !var1.contains("mode menu") && !var1.contains("step menu") && !var1.contains("staff menu") && !var1.contains("order mode") && !var1.contains("next stance") && !var1.contains("\"back\"") ? "do" : "nav";
            } else {
               return "do";
            }
         } else {
            return "set";
         }
      } else {
         return "undo";
      }
   }

   static boolean minor(String var0) {
      String var1 = hay(var0);
      return var1.contains("pathtool.ability4") || var1.contains("width or save") || var1.contains("pathtool.pick") || var1.contains("buildingstaff.pick") || var1.contains("buildingstaff.use") || var1.contains("mode menu") || var1.contains("staff menu");
   }

   static String suffix(String var0) {
      switch (var0) {
         case "nav" -> {
            return "Nav";
         }
         case "set" -> {
            return "Set";
         }
         case "undo" -> {
            return "Undo";
         }
         default -> {
            return "";
         }
      }
   }

   private static String rowBase(String var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0.trim();
         if (var1.equals("Aetherhaven/ToolHudHotkeyRow.ui")) {
            return "ToolHudHotkeyRow";
         } else {
            return var1.equals("Aetherhaven/ToolHudModifierHotkeyRow.ui") ? "ToolHudModifierHotkeyRow" : null;
         }
      }
   }

   static CustomUICommand[] rows(String var0, CustomUICommand[] var1) {
      boolean var2 = alsoHud(var0);
      HashMap<String, String> var3 = new HashMap<>();
      HashMap<String, String> var4 = new HashMap<>();

      for(CustomUICommand var8 : var1) {
         if (var8 != null && var8.type == CustomUICommandType.Set && var8.selector != null) {
            Matcher var9 = KEY_LABEL.matcher(var8.selector);
            if (var9.matches()) {
               var3.put(var9.group(1) + "[" + var9.group(2) + "]", var8.data);
            }

            Matcher var10 = DESC_LABEL.matcher(var8.selector);
            if (var10.matches()) {
               var4.put(var10.group(1) + "[" + var10.group(2) + "]", var8.data);
            }
         }
      }

      HashMap<String, Integer> var23 = new HashMap<>();
      HashMap<String, Integer> var24 = new HashMap<>();
      HashMap<String, String> var25 = new HashMap<>();
      int var26 = 0;
      ArrayList<String[]> var27 = new ArrayList<>();

      for(CustomUICommand var13 : var1) {
         if (var13 != null && var13.type == CustomUICommandType.Append && var13.selector != null) {
            String var14 = var13.selector;
            int var15 = (Integer)var23.merge(var14, 1, Integer::sum) - 1;
            String var16 = var14 + "[" + var15 + "]";
            String var17 = rowBase(var13.text);
            String var18 = var13.text;
            String var19 = var14;
            if (var17 != null) {
               String var20 = (String)var3.get(var16);
               boolean var21 = var2 && (var17.equals("ToolHudModifierHotkeyRow") || minor(var20));
               String var22 = cancels((String)var4.get(var16)) ? "undo" : role(var20);
               var18 = "Aetherhaven/" + var17 + "_Walk" + suffix(var22) + (var21 ? "Q" : "") + ".ui";
               if (var21) {
                  var19 = "#AlsoRows";
               }
            }

            if (var2) {
               int var35 = var19.equals("#AlsoRows") ? var26++ : (Integer)var24.merge(var14, 1, Integer::sum) - 1;
               var25.put(var16, var19 + "[" + var35 + "]");
            }

            var27.add(new String[]{var19, var18});
         } else {
            var27.add(null);
         }
      }

      ArrayList<CustomUICommand> var29 = new ArrayList<>();
      boolean var30 = false;

      for(int var31 = 0; var31 < var1.length; ++var31) {
         CustomUICommand var32 = var1[var31];
         if (var32 != null) {
            String[] var33 = (String[])var27.get(var31);
            if (var33 != null) {
               var32.selector = var33[0];
               var32.text = var33[1];
            } else if (var2 && var32.selector != null) {
               var32.selector = repoint(var32.selector, var25);
            }

            var29.add(var32);
            if (var2 && var32.type == CustomUICommandType.Clear && var32.selector != null && !var32.selector.equals("#AlsoRows") && !var30) {
               CustomUICommand var34 = new CustomUICommand();
               var34.type = CustomUICommandType.Clear;
               var34.selector = "#AlsoRows";
               var29.add(var34);
               var30 = true;
            }
         }
      }

      return (CustomUICommand[])var29.toArray(new CustomUICommand[0]);
   }

   private static String repoint(String var0, Map<String, String> var1) {
      int var2 = var0.indexOf(93);
      if (var2 < 0) {
         return var0;
      } else {
         String var3 = var0.substring(0, var2 + 1);
         String var4 = (String)var1.get(var3);
         return var4 == null ? var0 : var4 + var0.substring(var2 + 1);
      }
   }

   static String plain(String var0) {
      return plain((String)null, var0);
   }

   static String plain(String var0, String var1) {
      if (var1 == null) {
         return null;
      } else {
         for(String[] var5 : PLAIN) {
            if (var1.contains(var5[0] + "\"")) {
               return ManagementStyle.textFor(var0, var5[1]);
            }
         }

         String var7 = ManagementStyle.text(var1, (String)null);
         if (var7 != null) {
            for(String[] var6 : PLAIN_RAW) {
               if (var7.trim().equals(var6[0])) {
                  return ManagementStyle.textFor(var0, var6[1]);
               }
            }
         }

         return null;
      }
   }

   static String where(String[] var0, int var1, String var2) {
      for(int var3 = 0; var3 < var0.length; ++var3) {
         if (var0[var3].equals(var2)) {
            if (var3 < var1) {
               return (var1 == var0.length ? "Mode " : "Step ") + (var3 + 1) + " of " + var1;
            }

            return "Extra";
         }
      }

      return null;
   }

   private static final String WHERE_KEYS = "toolKeys.whereKeys";
   private static final Pattern WHERE_KEYS_ROW = Pattern.compile("^(#\\w+\\[\\d+\\]) #InfoLabel\\.Text(?:Spans)?$");

   /**
    * Diamond UI tool panels: the "where your keys are" footnote row is hidden. The keys already show bottom right in 5.0.
    * The row itself stays, so the row numbers after it do not move.
    */
   static CustomUICommand[] hideWhereKeys(CustomUICommand[] var0) {
      if (var0 == null) {
         return null;
      }
      ArrayList<CustomUICommand> var1 = new ArrayList<>(var0.length + 1);
      boolean var2 = false;
      for (CustomUICommand var3 : var0) {
         var1.add(var3);
         if (var3 != null && var3.type == CustomUICommandType.Set && var3.selector != null && var3.data != null && var3.data.contains(WHERE_KEYS)) {
            Matcher var4 = WHERE_KEYS_ROW.matcher(var3.selector);
            if (var4.matches()) {
               var1.addAll(Arrays.asList((new UICommandBuilder()).set(var4.group(1) + ".Visible", false).getCommands()));
               var2 = true;
            }
         }
      }
      return var2 ? var1.toArray(new CustomUICommand[0]) : var0;
   }
}
