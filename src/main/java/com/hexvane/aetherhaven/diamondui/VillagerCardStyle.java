package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class VillagerCardStyle {
   static final String OLD_UI = "Aetherhaven/CoreMasteryPage.ui";
   static final String NEW_UI = "Aetherhaven/CoreMasteryPage_Walk.ui";
   static final String PAGE_KEY = ".CoreMasteryPage";
   static final String TEX = "Aetherhaven/AetherWalk/";
   static final Map<String, String> SWAP = Map.of("Aetherhaven/CoreMasteryPage.ui", "Aetherhaven/CoreMasteryPage_Walk.ui", "Aetherhaven/ResidentNeeds.ui", "Aetherhaven/ResidentNeeds_Walk.ui", "Aetherhaven/HeartSlot.ui", "Aetherhaven/HeartSlot_Walk.ui", "Aetherhaven/CoreProfileReward.ui", "Aetherhaven/CoreProfileReward_Walk.ui", "Aetherhaven/CoreProfileRewardLocked.ui", "Aetherhaven/CoreProfileRewardLocked_Walk.ui", "Aetherhaven/CoreProfileGift.ui", "Aetherhaven/CoreProfileGift_Walk.ui", "Aetherhaven/CoreMasteryToolRow.ui", "Aetherhaven/CoreMasteryToolRow_Walk.ui");
   static final String HEARTS_HOST = "#Hearts";
   static final int NAME_WIDTH = 320;
   static final int NAME_SIZE = 26;
   static final int XP_WIDTH = 312;
   static final int RING = 12;
   static final int PIPS = 10;
   static final Map<String, String> NEED_COLOR = Map.of("Hunger", "#e08a6c", "Energy", "#e6c46a", "Fun", "#78d3c6");
   static final String GOLD = "#d6b46a";
   static final String UNLIT = "#3a3225";
   static final String CREAM = "#f3e5c5";
   private static final Pattern PIP = Pattern.compile("^#MasterySegments #Pip(\\d+)\\.Background$");
   private static final Pattern NEED = Pattern.compile("^#Profile(Hunger|Energy|Fun)Bar\\.Value$");
   private static final Pattern REWARD = Pattern.compile("^(#Rewards\\[\\d+\\]) #Status\\.TextSpans$");
   private static final Pattern GIFT = Pattern.compile("^(#Gifts\\[\\d+\\]) #Preference\\.Style\\.TextColor$");
   static final Map<String, String> PREF = Map.of("#deb08e", "#f0a8c0", "#99c7b5", "#8fd18f", "#a5b6c1", "#beb08c", "#d28f8f", "#d08a7a");
   private static final Map<UUID, Boolean> OURS = new ConcurrentHashMap<>();
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static volatile boolean started;
   private static volatile boolean warned;

   static void gone(UUID var0) {
      if (var0 != null) {
         OURS.remove(var0);
      }
   }

   private VillagerCardStyle() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            PacketAdapters.registerOutbound(VillagerCardStyle::onOutbound);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] villager card style off: " + String.valueOf(var1));
         }

      }
   }

   private static boolean enabled() {
      try {
         return AetherhavenWalkPlugin.config().villagerCardStyle;
      } catch (Throwable var1) {
         return true;
      }
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (var1 instanceof CustomPage var2) {
         if (var2.commands != null && isPage(var2.key, var2.commands)) {
            try {
               if (!enabled() || !Switches.diamond(var0)) {
                  return false;
               }

               CustomUICommand[] var3 = rewrite(var0 == null ? null : var0.getUuid(), var2.commands);
               if (var3 != null && var3.length > 0) {
                  CustomUICommand[] var4 = new CustomUICommand[var2.commands.length + var3.length];
                  System.arraycopy(var2.commands, 0, var4, 0, var2.commands.length);
                  System.arraycopy(var3, 0, var4, var2.commands.length, var3.length);
                  var2.commands = var4;
               }
            } catch (Throwable var5) {
               if (!warned) {
                  warned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] villager card style: " + String.valueOf(var5));
               }
            }
         }
      }

      return false;
   }

   static boolean isPage(String var0, CustomUICommand[] var1) {
      if (var0 != null && var0.endsWith(".CoreMasteryPage")) {
         return true;
      } else {
         if (var1 != null) {
            for(CustomUICommand var5 : var1) {
               if (var5 != null && var5.type == CustomUICommandType.Append && var5.text != null && "Aetherhaven/CoreMasteryPage.ui".equals(var5.text.trim())) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   static CustomUICommand[] rewrite(UUID var0, CustomUICommand[] var1) {
      boolean var2 = false;

      for(CustomUICommand var6 : var1) {
         if (var6 != null && var6.type == CustomUICommandType.Append && var6.text != null && "Aetherhaven/CoreMasteryPage.ui".equals(var6.text.trim())) {
            var2 = true;
         }
      }

      if (var2 && var0 != null) {
         OURS.put(var0, true);
      }

      if (!var2 && var0 != null && !(Boolean)OURS.getOrDefault(var0, false)) {
         return null;
      } else {
         String var20 = null;
         Double var21 = null;
         boolean[] var22 = new boolean[10];
         boolean var23 = false;
         LinkedHashMap<String, Double> var7 = new LinkedHashMap<>();
         LinkedHashMap<String, Boolean> var8 = new LinkedHashMap<>();
         LinkedHashMap<String, String> var9 = new LinkedHashMap<>();

         for(CustomUICommand var13 : var1) {
            if (var13 != null) {
               if (var13.type == CustomUICommandType.Append && var13.text != null) {
                  String var33 = var13.text.trim();
                  String var37 = (String)SWAP.get(var33);
                  if (var37 != null && (!var33.equals("Aetherhaven/HeartSlot.ui") || "#Hearts".equals(var13.selector))) {
                     var13.text = var37;
                  }
               } else if (var13.type == CustomUICommandType.Set && var13.selector != null && var13.data != null) {
                  String var14 = var13.selector;
                  if (var14.equals("#VillagerName.Text")) {
                     var20 = ProfileStyle.string(var13.data);
                  } else if (var14.equals("#MasteryXpBar.Value")) {
                     var21 = ProfileStyle.number(var13.data);
                  } else {
                     Matcher var15 = PIP.matcher(var14);
                     if (var15.matches()) {
                        int var39 = Integer.parseInt(var15.group(1));
                        if (var39 >= 0 && var39 < 10) {
                           var22[var39] = var13.data.toLowerCase(Locale.ROOT).contains("#d4b36a");
                        }

                        var23 = true;
                     } else {
                        var15 = NEED.matcher(var14);
                        if (var15.matches()) {
                           Double var38 = ProfileStyle.number(var13.data);
                           if (var38 != null) {
                              var7.put(var15.group(1), var38);
                           }
                        } else {
                           var15 = REWARD.matcher(var14);
                           if (var15.matches()) {
                              var8.put(var15.group(1), var13.data.contains("reward.ready"));
                           } else {
                              var15 = GIFT.matcher(var14);
                              if (var15.matches()) {
                                 String var16 = var13.data.toLowerCase(Locale.ROOT);

                                 for(var var18 : PREF.entrySet()) {
                                    int var19 = var16.indexOf((String)var18.getKey());
                                    if (var19 >= 0) {
                                       String var10001 = var13.data.substring(0, var19);
                                       var13.data = var10001 + (String)var18.getValue() + var13.data.substring(var19 + ((String)var18.getKey()).length());
                                       var9.put(var15.group(1), (String)var18.getValue());
                                       break;
                                    }
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }

         UICommandBuilder var24 = new UICommandBuilder();
         boolean var25 = false;
         if (var20 != null) {
            nameCommands(var24, var20);
            var25 = true;
         }

         if (var23) {
            for(int var26 = 0; var26 < 10; ++var26) {
               var24.setObject("#MasterySegments #Pip" + var26 + ".Background", ProfileStyle.pip(var22[var26] ? "#d6b46a" : "#3a3225"));
            }

            var25 = true;
         }

         if (var21 != null) {
            fill(var24, "#XpFill", ProfileStyle.xpWidth(var21, 312));
            var25 = true;
         }

         for(var var30 : var7.entrySet()) {
            ringCommands(var24, (String)var30.getKey(), (Double)var30.getValue());
            var25 = true;
         }

         for(var var31 : var8.entrySet()) {
            rewardCommands(var24, (String)var31.getKey(), (Boolean)var31.getValue());
            var25 = true;
         }

         for(var var32 : var9.entrySet()) {
            var24.setObject((String)var32.getKey() + " #Accent.Background", (new PatchStyle()).setColor(Value.of((String)var32.getValue())));
            var25 = true;
         }

         return var25 ? var24.getCommands() : null;
      }
   }

   static void rewardCommands(UICommandBuilder var0, String var1, boolean var2) {
      var0.set(var1 + " #Status.Style.TextColor", var2 ? "#d6b46a" : "#8fd18f");
      if (var2) {
         var0.setObject(var1 + " #Frame.Background", (new PatchStyle(Value.of("Aetherhaven/AetherWalk/ShopBtnHover.png"))).setBorder(Value.of(8)));
         var0.setObject(var1 + " #Node.Background", (new PatchStyle(Value.of("Aetherhaven/AetherWalk/ShopDiamond.png"))).setBorder(Value.of(0)).setColor(Value.of("#f3e5c5")));
      }

   }

   static void ringCommands(UICommandBuilder var0, String var1, double var2) {
      double var4 = Double.isNaN(var2) ? (double)0.0F : Math.max((double)0.0F, Math.min((double)1.0F, var2));
      int var6 = (int)Math.round(var4 * (double)12.0F);
      String var7 = (String)NEED_COLOR.getOrDefault(var1, "#d6b46a");

      for(int var8 = 0; var8 < 12; ++var8) {
         var0.setObject("#" + var1 + "R" + var8 + ".Background", ProfileStyle.pip(var8 < var6 ? var7 : "#3a3225"));
      }

      var0.set("#" + var1 + "Pct.Text", Math.round(var4 * (double)100.0F) + "%");
   }

   static void fill(UICommandBuilder var0, String var1, int var2) {
      Anchor var3 = new Anchor();
      var3.setLeft(Value.of(0));
      var3.setTop(Value.of(0));
      var3.setWidth(Value.of(var2));
      var3.setHeight(Value.of(6));
      var0.setObject(var1 + ".Anchor", var3);
   }

   static void nameCommands(UICommandBuilder var0, String var1) {
      String var2 = var1.trim();
      if (NameFont.supports(var2)) {
         NameFont.show(var0, "#CmNameGlyphs", "CMG", var2, (double)26.0F, (double)320.0F, 40, 0, (String)null);
         var0.set("#CmNameGlyphs.Visible", true);
         var0.set("#VillagerName.Visible", false);
      } else {
         var0.set("#CmNameGlyphs.Visible", false);
         var0.set("#VillagerName.Visible", true);
      }

   }
}
