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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonDocument;

final class ProfileStyle {
   static final String OLD_UI = "Aetherhaven/TownsfolkProfilePage.ui";
   static final String NEW_UI = "Aetherhaven/TownsfolkProfilePage_Walk.ui";
   static final String OLD_ATTR = "Aetherhaven/TownsfolkAttributeCard.ui";
   static final String NEW_ATTR = "Aetherhaven/TownsfolkAttributeCard_Walk.ui";
   static final String OLD_SKILL = "Aetherhaven/TownsfolkSkillCard.ui";
   static final String NEW_SKILL = "Aetherhaven/TownsfolkSkillCard_Walk.ui";
   static final String PAGE_KEY = ".TownsfolkProfilePage";
   static final String TEX = "Aetherhaven/AetherWalk/";
   static final String ICON_DIR = "UI/Custom/Aetherhaven/AetherWalk/PfIco_";
   static final int NAME_WIDTH = 340;
   static final int NAME_SIZE = 26;
   static final int XP_WIDTH = 324;
   static final int ATTR_STEPS = 20;
   static final int SKILL_STEPS = 10;
   static final String[] ATTR_TILE = new String[]{"coral", "blue", "green", "gold", "teal"};
   static final String[] ATTR_COLOR = new String[]{"#e08a6c", "#8fb0e8", "#8fd18f", "#e6c46a", "#78d3c6"};
   static final String GOLD = "#d6b46a";
   static final String UNLIT = "#3a3225";
   static final String BAR_UNLIT = "#2c261d";
   static final String DIM = "#6d6658";
   private static final Pattern CARD = Pattern.compile("^(#Attributes\\[(\\d+)\\]|#SkillRow\\d+\\[\\d+\\])( .*)?$");
   private static final Pattern PIP = Pattern.compile("^#(Mastery)?Pip(\\d+)\\.Background$");
   private static final Pattern FIRST_INT = Pattern.compile("(\\d+)");
   private static final Map<UUID, Boolean> OURS = new ConcurrentHashMap<>();
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static volatile boolean started;
   private static volatile boolean warned;
   private static final List<String> KNOWN = new ArrayList<>(List.of("strength", "open-book", "vitality", "dexterity", "speed", "forge", "bull", "farming", "pickaxe", "hammer", "alchemy", "woodworking", "leather", "food-tray", "crate", "dollar_coin_icon_256", "jewelery"));

   static void gone(UUID var0) {
      if (var0 != null) {
         OURS.remove(var0);
      }
   }

   private ProfileStyle() {
   }

   static synchronized void start() {
      if (!started) {
         started = true;

         try {
            PacketAdapters.registerOutbound(ProfileStyle::onOutbound);
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] villager profile style off: " + String.valueOf(var1));
         }

      }
   }

   private static boolean enabled() {
      try {
         return AetherhavenWalkPlugin.config().profileStyle;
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
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] villager profile style: " + String.valueOf(var5));
               }
            }
         }
      }

      return false;
   }

   static boolean isPage(String var0, CustomUICommand[] var1) {
      if (var0 != null && var0.endsWith(".TownsfolkProfilePage")) {
         return true;
      } else {
         if (var1 != null) {
            for(CustomUICommand var5 : var1) {
               if (var5 != null && var5.type == CustomUICommandType.Append && var5.text != null && "Aetherhaven/TownsfolkProfilePage.ui".equals(var5.text.trim())) {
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
         if (var6 != null && var6.type == CustomUICommandType.Append && var6.text != null && "Aetherhaven/TownsfolkProfilePage.ui".equals(var6.text.trim())) {
            var2 = true;
         }
      }

      if (var2 && var0 != null) {
         OURS.put(var0, true);
      }

      if (!var2 && var0 != null && !(Boolean)OURS.getOrDefault(var0, false)) {
         return null;
      } else {
         LinkedHashMap<String, Card> var24 = new LinkedHashMap<>();
         String var25 = null;
         Integer var26 = null;
         Integer var27 = null;
         Integer var7 = null;
         Double var8 = null;
         boolean[] var9 = new boolean[20];
         boolean var10 = false;

         for(CustomUICommand var14 : var1) {
            if (var14 != null) {
               if (var14.type == CustomUICommandType.Append && var14.text != null) {
                  String var34 = var14.text.trim();
                  if ("Aetherhaven/TownsfolkProfilePage.ui".equals(var34)) {
                     var14.text = "Aetherhaven/TownsfolkProfilePage_Walk.ui";
                  } else if ("Aetherhaven/TownsfolkAttributeCard.ui".equals(var34)) {
                     var14.text = "Aetherhaven/TownsfolkAttributeCard_Walk.ui";
                  } else if ("Aetherhaven/TownsfolkSkillCard.ui".equals(var34)) {
                     var14.text = "Aetherhaven/TownsfolkSkillCard_Walk.ui";
                  }
               } else if (var14.type == CustomUICommandType.Set && var14.selector != null && var14.data != null) {
                  switch (var14.selector) {
                     case "#Identity.Text":
                        var25 = string(var14.data);
                        break;
                     case "#Summary.Text":
                        var26 = firstInt(string(var14.data));
                        break;
                     case "#SkillPoints.Text":
                        var27 = firstInt(string(var14.data));
                        break;
                     case "#AttributePoints.Text":
                        var7 = firstInt(string(var14.data));
                        break;
                     case "#MasteryXpBar.Value":
                        var8 = number(var14.data);
                        break;
                     default:
                        Matcher var18 = PIP.matcher(var14.selector);
                        if (var18.matches() && var18.group(1) != null) {
                           int var36 = Integer.parseInt(var18.group(2));
                           if (var36 >= 0 && var36 < var9.length) {
                              var9[var36] = var14.data.toLowerCase(Locale.ROOT).contains("#d4b36a");
                           }

                           var10 = true;
                        } else {
                           Matcher var19 = CARD.matcher(var14.selector);
                           if (var19.matches() && var19.group(3) != null) {
                              Card var20 = (Card)var24.computeIfAbsent(var19.group(1), (var0x) -> new Card());
                              var20.attribute = var19.group(1).startsWith("#Attributes");
                              if (var20.attribute) {
                                 var20.index = Integer.parseInt(var19.group(2));
                              }

                              String var21 = var19.group(3).trim();
                              if (var21.equals("#Level.Text")) {
                                 Integer var22 = firstInt(string(var14.data));
                                 if (var22 != null) {
                                    var20.level = var22;
                                 }
                              } else if (var21.equals("#Icon.AssetPath")) {
                                 String var37 = string(var14.data);
                                 String var23 = iconPath(var37);
                                 if (var23 != null) {
                                    var14.data = "{\"0\":\"" + var23 + "\"}";
                                 }
                              } else {
                                 Matcher var38 = Pattern.compile("^#Pip(\\d+)\\.Background$").matcher(var21);
                                 if (var38.matches()) {
                                    int var39 = Integer.parseInt(var38.group(1));
                                    if (var39 >= 0 && var39 < var20.lit.length) {
                                       var20.lit[var39] = var14.data.toLowerCase(Locale.ROOT).contains("#7caf96");
                                    }

                                    var20.pips = true;
                                 }
                              }
                           }
                        }
                  }
               }
            }
         }

         UICommandBuilder var28 = new UICommandBuilder();
         boolean var29 = false;
         if (var25 != null) {
            nameCommands(var28, var25);
            var29 = true;
         }

         if (var26 != null) {
            var28.set("#MasteryNum.Text", Integer.toString(var26));
            var29 = true;
         }

         if (var27 != null) {
            var28.set("#SkillPtsNum.Text", Integer.toString(var27));
            var28.set("#SkillPtsNum.Style.TextColor", var27 > 0 ? "#d6b46a" : "#6d6658");
            var29 = true;
         }

         if (var7 != null) {
            var28.set("#AttrPtsNum.Text", Integer.toString(var7));
            var28.set("#AttrPtsNum.Style.TextColor", var7 > 0 ? "#d6b46a" : "#6d6658");
            var29 = true;
         }

         if (var8 != null) {
            Anchor var30 = new Anchor();
            var30.setLeft(Value.of(0));
            var30.setTop(Value.of(0));
            var30.setWidth(Value.of(xpWidth(var8)));
            var30.setHeight(Value.of(6));
            var28.setObject("#XpFill.Anchor", var30);
            var29 = true;
         }

         if (var10) {
            for(int var31 = 0; var31 < var9.length; ++var31) {
               var28.setObject("#MasteryPip" + var31 + ".Background", pip(var9[var31] ? "#d6b46a" : "#3a3225"));
            }

            var29 = true;
         }

         for(var var33 : var24.entrySet()) {
            Card var35 = (Card)var33.getValue();
            if (var35.attribute) {
               attributeCommands(var28, (String)var33.getKey(), var35);
               var29 = true;
            } else if (var35.pips || var35.level >= 0) {
               skillCommands(var28, (String)var33.getKey(), var35);
               var29 = true;
            }
         }

         return var29 ? var28.getCommands() : null;
      }
   }

   static void attributeCommands(UICommandBuilder var0, String var1, Card var2) {
      int var3 = Math.max(0, Math.min(ATTR_TILE.length - 1, var2.index));
      String var4 = ATTR_COLOR[var3];
      String var10001 = var1 + ".Background";
      String var10004 = ATTR_TILE[var3];
      var0.setObject(var10001, (new PatchStyle(Value.of("Aetherhaven/AetherWalk/PfTile_" + var10004 + ".png"))).setBorder(Value.of(14)));
      var0.set(var1 + " #Level.Style.TextColor", var4);
      int var5 = Math.max(0, Math.min(20, var2.level));

      for(int var6 = 0; var6 < 20; ++var6) {
         var0.setObject(var1 + " #Seg" + var6 + ".Background", (new PatchStyle()).setColor(Value.of(var6 < var5 ? var4 : "#2c261d")));
      }

   }

   static void skillCommands(UICommandBuilder var0, String var1, Card var2) {
      if (var2.pips) {
         for(int var3 = 0; var3 < 10; ++var3) {
            var0.setObject(var1 + " #Pip" + var3 + ".Background", pip(var2.lit[var3] ? "#d6b46a" : "#3a3225"));
         }
      }

      boolean var4 = var2.level == 0;
      var0.set(var1 + " #Name.Style.TextColor", var4 ? "#6d6658" : "#f3e5c5");
      var0.set(var1 + " #Level.Style.TextColor", var4 ? "#6d6658" : "#d6b46a");
   }

   static PatchStyle pip(String var0) {
      return (new PatchStyle(Value.of("Aetherhaven/AetherWalk/TM_Pip.png"))).setColor(Value.of(var0));
   }

   static void nameCommands(UICommandBuilder var0, String var1) {
      String var2 = var1.trim();
      if (NameFont.supports(var2)) {
         NameFont.show(var0, "#PfNameGlyphs", "PFG", var2, (double)26.0F, (double)340.0F, 40, 0, (String)null);
         var0.set("#PfNameGlyphs.Visible", true);
         var0.set("#Identity.Visible", false);
      } else {
         var0.set("#PfNameGlyphs.Visible", false);
         var0.set("#Identity.Visible", true);
      }

   }

   static String iconPath(String var0) {
      if (var0 == null) {
         return null;
      } else {
         String var1 = var0.trim();
         int var2 = var1.lastIndexOf(47);
         String var3 = var2 >= 0 ? var1.substring(var2 + 1) : var1;
         if (!var3.endsWith(".png")) {
            return null;
         } else {
            String var4 = var3.substring(0, var3.length() - 4);
            return KNOWN.contains(var4) ? "UI/Custom/Aetherhaven/AetherWalk/PfIco_" + var4 + ".png" : null;
         }
      }
   }

   static int xpWidth(double var0) {
      return xpWidth(var0, 324);
   }

   static int xpWidth(double var0, int var2) {
      double var3 = Double.isNaN(var0) ? (double)0.0F : Math.max((double)0.0F, Math.min((double)1.0F, var0));
      return (int)Math.round((double)var2 * var3);
   }

   static String string(String var0) {
      try {
         BsonDocument var1 = BsonDocument.parse(var0);
         return var1.get("0").isString() ? var1.get("0").asString().getValue() : "";
      } catch (Throwable var2) {
         return "";
      }
   }

   static Double number(String var0) {
      try {
         return BsonDocument.parse(var0).get("0").asNumber().doubleValue();
      } catch (Throwable var2) {
         return null;
      }
   }

   static Integer firstInt(String var0) {
      if (var0 == null) {
         return null;
      } else {
         Matcher var1 = FIRST_INT.matcher(var0);
         return var1.find() ? Integer.valueOf(var1.group(1)) : null;
      }
   }

   static List<String> uiFiles() {
      return List.of("Aetherhaven/TownsfolkProfilePage_Walk.ui", "Aetherhaven/TownsfolkAttributeCard_Walk.ui", "Aetherhaven/TownsfolkSkillCard_Walk.ui");
   }

   private static final class Card {
      int level = -1;
      boolean attribute;
      int index;
      String icon;
      final boolean[] lit = new boolean[10];
      boolean pips;
   }
}
