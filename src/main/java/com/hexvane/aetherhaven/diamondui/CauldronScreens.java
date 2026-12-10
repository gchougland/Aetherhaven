package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bson.BsonDocument;
import org.bson.BsonValue;

final class CauldronScreens {
   static final int BEATS = 10;
   static final int CHARGE_SEGMENTS = 8;
   static final int DOTS = 8;
   static final int EDGE = 1;
   static final int JITTER = 5;
   static final int STAGE_X = 810;
   static final int BEAT_STEP = 22;
   static final int TICK_TOP = 512;
   static final int FLASK_X = 980;
   static final int OF_TOP = 66;
   static final int OF_H = 21;
   static final String KEY = "aetherhaven_alchemy.aetherhaven.cauldron.";
   static final String PICK = "Pick the move that lands in the glowing zone.";
   static final String UNKNOWN_PROPERTY = "Unknown property. Brew to discover.";
   static final String CREAM = "#f3e5c5";
   static final String BODY = "#e6dcc0";
   static final String DIM = "#beb08c";
   static final String DIMMER = "#96896c";
   static final String GOLD = "#d6b46a";
   static final String GREEN = "#8fd18f";
   static final String ROSE = "#e8a0a0";
   static final String INK = "#1b1f29";
   static final String FAINT = "#6d6658";
   static final String[] MOVES = new String[]{"Stoke", "Wait", "Stir"};
   private static final String[] PIPS = new String[]{"#PipStoke", "#PipWait", "#PipStir"};
   private static final Pattern SUMMARY = Pattern.compile("^\\s*(.*?)\\s*LABORATORY\\s*\\|\\s*Mastery\\s+(\\d+)\\s*/\\s*(\\d+)\\s*\\|\\s*(\\d+)\\s+ingredient", 2);
   private static final Pattern FLASK = Pattern.compile("Flask\\s+(\\d+)\\s+of\\s+(\\d+)\\s*\\|\\s*(\\d+)\\s*/\\s*(\\d+)\\s+charges", 2);
   private static final Pattern ROW = Pattern.compile("^#Ingredients\\[(\\d+)]( #(\\w+))?\\.(\\w+)$");
   private static final Pattern SLOT = Pattern.compile("^#Slot(\\d) #(\\w+)\\.(\\w+)$");
   private static final Pattern BAG = Pattern.compile("^Bag:\\s*(\\d+)(?:\\s+Town storage:\\s*(\\d+))?\\s*$");
   private static final Pattern NEED = Pattern.compile("^Requires (\\d+) for this flask\\. You have (\\d+)\\.$");
   private static final Pattern COST = Pattern.compile("consumes (\\d+) of each", 2);
   private static final Pattern UPGRADE = Pattern.compile("^Next:\\s*(\\d+) charges\\s*\\|\\s*Mastery\\s*(\\d+)\\s*\\nRequires\\s+(.+)$");
   private static final Map<UUID, Model> MODELS = new ConcurrentHashMap<>();

   static void gone(UUID var0) {
      if (var0 != null) {
         MODELS.remove(var0);
      }
   }

   private CauldronScreens() {
   }

   static int gaugeY(int var0) {
      return 8 + var0 * 3;
   }

   static int pipHeat(int var0) {
      return Math.round((float)var0 / 3.0F);
   }

   static int bandWidth(int var0) {
      return Math.max(0, (var0 - 6) / 3);
   }

   static int bandCentre(int var0, int var1) {
      int var2 = bandWidth(var1);
      return Math.round((float)(var0 - 5 + 3 * var2 / 2) / 3.0F);
   }

   static int bandBottom(int var0, int var1) {
      return 8 + 3 * var0 - 3 * var1 / 2 - 3;
   }

   static Verdict verdict(int var0, int var1, int var2, int var3) {
      int var4 = (var3 + 1) / 2;
      int var5 = 100 - (var3 + 1) / 2;
      int var6 = Integer.compare(var1, var2);
      if (var6 == 0) {
         var6 = 1;
      }

      int var7 = var1 + var6 * 5;
      int var8 = var1 - var6 * 5;
      if (var7 >= var4 && var7 <= var5 && var8 >= var4 && var8 <= var5 && var1 > var4 && var1 < var5) {
         double var9 = (double)var3 / (double)2.0F + (double)1.0F;
         double var11 = (double)Math.abs(var0 - var1);
         if (var11 + (double)5.0F <= var9) {
            return CauldronScreens.Verdict.SURE;
         } else {
            return var11 - (double)5.0F > var9 ? CauldronScreens.Verdict.MISS : CauldronScreens.Verdict.MAYBE;
         }
      } else {
         return CauldronScreens.Verdict.UNKNOWN;
      }
   }

   private static BsonValue value(String var0) {
      try {
         return BsonDocument.parse(var0).get("0");
      } catch (Throwable var2) {
         return null;
      }
   }

   private static Integer intOf(BsonValue var0) {
      if (var0 == null) {
         return null;
      } else {
         try {
            if (var0.isNumber()) {
               return var0.asNumber().intValue();
            }

            if (var0.isString()) {
               return Integer.parseInt(var0.asString().getValue().trim());
            }
         } catch (Throwable var2) {
         }

         return null;
      }
   }

   static int[] anchorOf(String var0) {
      BsonValue var1 = value(var0);
      if (var1 != null && var1.isDocument()) {
         BsonDocument var2 = var1.asDocument();
         Integer var3 = intOf(var2.get("Bottom"));
         Integer var4 = intOf(var2.get("Height"));
         return var3 != null && var4 != null ? new int[]{var3, var4} : null;
      } else {
         return null;
      }
   }

   static String messageId(String var0) {
      BsonValue var1 = value(var0);
      if (var1 != null && var1.isDocument() && var1.asDocument().containsKey("MessageId")) {
         BsonValue var2 = var1.asDocument().get("MessageId");
         return var2.isString() ? var2.asString().getValue() : null;
      } else {
         return null;
      }
   }

   static Integer param(String var0, String var1) {
      BsonValue var2 = value(var0);
      if (var2 != null && var2.isDocument()) {
         BsonValue var3 = var2.asDocument().get("Params");
         return var3 != null && var3.isDocument() ? intOf(var3.asDocument().get(var1)) : null;
      } else {
         return null;
      }
   }

   private static boolean isTrue(String var0) {
      return var0 != null && var0.contains("true");
   }

   private static String plain(String var0, String var1) {
      String var2 = ManagementStyle.text(var0, var1);
      return var2 == null ? "" : var2;
   }

   static boolean apply(PlayerRef var0, CustomUICommand[] var1, boolean var2, UICommandBuilder var3, String var4) {
      return apply(var0 == null ? null : var0.getUuid(), var1, var2, var3, var4);
   }

   static boolean apply(UUID var0, CustomUICommand[] var1, boolean var2, UICommandBuilder var3, String var4) {
      Model var5 = var0 == null ? new Model() : (var2 ? reset(var0) : (Model)MODELS.computeIfAbsent(var0, (var0x) -> new Model()));
      String var6 = null;
      boolean var7 = false;
      boolean var8 = false;
      TreeMap<Integer, Row> var9 = new TreeMap<>();
      HashMap<String, Integer> var10 = new HashMap<>();
      Boolean var11 = null;

      for(CustomUICommand var15 : var1) {
         if (var15 != null && var15.selector != null) {
            if (var15.type == CustomUICommandType.Clear && var15.selector.equals("#Ingredients")) {
               var7 = true;
            } else if (var15.type == CustomUICommandType.Set && var15.data != null) {
               Matcher var16 = ROW.matcher(var15.selector);
               if (var16.matches()) {
                  Row var23 = var9.computeIfAbsent(Integer.parseInt(var16.group(1)), (var0x) -> new Row());
                  String var25 = var16.group(3);
                  String var26 = var16.group(4);
                  if (var25 == null) {
                     if (var26.equals("Disabled")) {
                        var23.disabled = isTrue(var15.data);
                     } else if (var26.equals("TooltipText")) {
                        var23.tooltip = plain(var15.data, var4);
                     }
                  } else if (var25.equals("Name") && var26.equals("Text")) {
                     var23.name = plain(var15.data, var4);
                  } else if (var25.equals("Count") && var26.equals("Text")) {
                     String var33 = plain(var15.data, var4);
                     if (BAG.matcher(var33).matches()) {
                        var23.count = var33;
                     } else {
                        var23.issue = var33;
                     }
                  } else if (var25.equals("Property") && var26.equals("Text")) {
                     var23.property = plain(var15.data, var4);
                  } else if (var25.equals("Mark") && var26.equals("Visible")) {
                     var23.mark = isTrue(var15.data);
                  }
               } else {
                  Matcher var17 = SLOT.matcher(var15.selector);
                  if (var17.matches()) {
                     int var24 = Integer.parseInt(var17.group(1));
                     if (var24 < 3 && var17.group(3).equals("Visible")) {
                        if (var17.group(2).equals("Lock")) {
                           var5.slotLocked[var24] = isTrue(var15.data);
                        }

                        if (var17.group(2).equals("Icon")) {
                           var5.slotFilled[var24] = isTrue(var15.data);
                        }

                        var8 = true;
                     }
                  } else {
                     switch (var15.selector) {
                        case "#Summary.Text":
                           var5.summary = plain(var15.data, var4);
                           break;
                        case "#FlaskState.TextSpans":
                           var5.flask = plain(var15.data, var4);
                           break;
                        case "#NextFlask.Disabled":
                           var5.nextDisabled = isTrue(var15.data);
                           break;
                        case "#Brew.Disabled":
                           var5.fillDisabled = isTrue(var15.data);
                           break;
                        case "#UpgradeInfo.Text":
                           var5.upgradeInfo = plain(var15.data, var4);
                           break;
                        case "#Cost.Text":
                           var5.cost = plain(var15.data, var4);
                           break;
                        case "#FillNote.TextSpans":
                           var5.fillNote = plain(var15.data, var4);
                           break;
                        case "#BrewCount.TextSpans":
                           Integer var31 = param(var15.data, "played");
                           Integer var35 = param(var15.data, "inside");
                           if (var31 != null && var35 != null) {
                              track(var5, var31, var35);
                              break;
                           }

                           track(var5, 0, 0);
                           break;
                        case "#BrewTitle.TextSpans":
                           String var30 = messageId(var15.data);
                           var5.title = var30 == null ? "" : var30.substring(var30.lastIndexOf(46) + 1);
                           Integer var34 = param(var15.data, "beats");
                           if (var34 != null) {
                              var5.beats = var34;
                           }

                           var5.titleText = plain(var15.data, var4);
                           break;
                        case "#BrewTitle.Style.TextColor":
                           var15.data = var15.data.replace("#e4c987", "#f3e5c5").replace("#c8f7d8", "#8fd18f").replace("#fff0b8", "#d6b46a");
                           break;
                        case "#BrewRule.TextSpans":
                           Integer var29 = param(var15.data, "beats");
                           Integer var21 = param(var15.data, "great");
                           Integer var22 = param(var15.data, "perfect");
                           if (var29 != null) {
                              var5.beats = var29;
                           }

                           if (var21 != null) {
                              var5.great = var21;
                           }

                           if (var22 != null) {
                              var5.perfect = var22;
                           }
                           break;
                        case "#BrewLine.TextSpans":
                           String var28 = messageId(var15.data);
                           if (var28 != null && (var28.endsWith("brew.lineFirst") || var28.endsWith("brew.lineReady"))) {
                              var6 = "Pick the move that lands in the glowing zone.";
                           }

                           var5.duration = var28 != null && var28.endsWith("brew.resultBetter") ? param(var15.data, "duration") : null;
                           var5.restore = var28 != null && var28.endsWith("brew.resultBetter") ? param(var15.data, "restore") : null;
                           break;
                        case "#BrewDrift.TextSpans":
                           String var27 = messageId(var15.data);
                           var11 = var27 == null ? null : (var27.endsWith("driftUp") ? Boolean.TRUE : (var27.endsWith("driftDown") ? Boolean.FALSE : null));
                           break;
                        case "#MoveRow.Visible":
                           var5.moving = isTrue(var15.data);
                           break;
                        case "#StartRow.Visible":
                           var5.startRow = isTrue(var15.data);
                           break;
                        case "#Start.TextSpans":
                           String var20 = messageId(var15.data);
                           var5.again = var20 != null && var20.endsWith("brew.again");
                           break;
                        case "#BannerGreat.Visible":
                           var5.bannerGreat = isTrue(var15.data);
                           break;
                        case "#BannerPerfect.Visible":
                           var5.bannerPerfect = isTrue(var15.data);
                           break;
                        case "#Ghost.Visible":
                           var5.ghostOn = isTrue(var15.data);
                           break;
                        case "#Ghost.Anchor":
                           var5.ghost = anchorOf(var15.data);
                           break;
                        case "#Band.Anchor":
                           var5.band = anchorOf(var15.data);
                           break;
                        case "#Marker.Anchor":
                           var5.marker = anchorOf(var15.data);
                           break;
                        default:
                           for(int var32 = 0; var32 < PIPS.length; ++var32) {
                              String var10001 = PIPS[var32];
                              if (var15.selector.equals(var10001 + ".Anchor")) {
                                 int[] var36 = anchorOf(var15.data);
                                 var5.pips[var32] = var36 == null ? -1 : var36[0];
                              }

                              var10001 = MOVES[var32];
                              if (var15.selector.equals("#" + var10001 + "Note.TextSpans")) {
                                 Integer var37 = param(var15.data, "amount");
                                 if (var37 != null) {
                                    var10.put(MOVES[var32], var37);
                                 }
                              }
                           }
                     }
                  }
               }
            }
         }
      }

      if (var6 != null) {
         var3.set("#BrewLine.TextSpans", Message.raw(var6));
      }

      header(var3, var5);
      steps(var3, var5);
      stage(var3, var5);
      beats(var3, var5);
      cards(var3, var5, var10);
      gauge(var3, var5, var11);
      if (var8) {
         slots(var3, var5);
      }

      flask(var3, var5);
      ladder(var3, var5);
      fill(var3, var5);
      upgrades(var3, var5);
      if (!var9.isEmpty() || var7) {
         ingredients(var3, var5, var9, var7);
      }

      return true;
   }

   private static Model reset(UUID var0) {
      Model var1 = new Model();
      MODELS.put(var0, var1);
      return var1;
   }

   static void track(Model var0, int var1, int var2) {
      var0.played = var1;
      var0.inside = var2;
      if (var1 <= 0) {
         var0.history.clear();
         var0.lastInside = 0;
      } else {
         if (var1 < var0.history.size()) {
            var0.history.clear();
            var0.lastInside = 0;
         }

         while(var0.history.size() < var1) {
            boolean var3 = var0.history.size() == var1 - 1;
            var0.history.add(var3 ? var2 > var0.lastInside : var0.history.size() < var2);
         }

         var0.lastInside = var2;
      }
   }

   static boolean done(Model var0) {
      return var0.title != null && (var0.title.equals("titleGood") || var0.title.equals("titleGreat") || var0.title.equals("titlePerfect"));
   }

   static int quality(Model var0) {
      if (!done(var0)) {
         return 0;
      } else {
         return var0.title.equals("titlePerfect") ? 2 : (var0.title.equals("titleGreat") ? 1 : 0);
      }
   }

   static boolean anyChosen(Model var0) {
      for(boolean var4 : var0.slotFilled) {
         if (var4) {
            return true;
         }
      }

      return var0.title != null && !var0.title.equals("titleEmpty") && !var0.title.isEmpty();
   }

   static void header(UICommandBuilder var0, Model var1) {
      if (var1.summary != null) {
         Matcher var2 = SUMMARY.matcher(var1.summary);
         if (var2.find()) {
            String var3 = var2.group(1);
            var3 = var3.isEmpty() ? "" : var3.substring(0, 1).toUpperCase(Locale.ROOT) + var3.substring(1).toLowerCase(Locale.ROOT);
            var0.set("#SumLab.Text", var3);
            ofPair(var0, "#SumMastery", var2.group(2), "of " + var2.group(3), 150);
            ofPair(var0, "#SumSlots", var2.group(4), "of 3", 250);
         } else {
            var0.set("#SumLab.Text", var1.summary);
            var0.set("#SumMastery.Text", "");
            var0.set("#SumMasteryOf.Text", "");
            var0.set("#SumSlots.Text", "");
            var0.set("#SumSlotsOf.Text", "");
         }

      }
   }

   private static void ofPair(UICommandBuilder var0, String var1, String var2, String var3, int var4) {
      var0.set(var1 + ".Text", var2);
      var0.set(var1 + "Of.Text", var3);
      var0.setObject(var1 + "Of.Anchor", anchor(var4 + 12 + 10 * Math.max(0, var2.length() - 1), 66, 50, 21));
   }

   static int step(Model var0) {
      if (done(var0)) {
         return 2;
      } else {
         return !var0.moving && !anyChosen(var0) ? 0 : 1;
      }
   }

   static void steps(UICommandBuilder var0, Model var1) {
      int var2 = step(var1);

      for(int var3 = 0; var3 < 3; ++var3) {
         boolean var4 = var3 == var2;
         boolean var5 = var3 < var2;
         int var6 = var3 + 1;
         var0.set("#Step" + var6 + "On.Visible", var4);
         var0.set("#Step" + var6 + "Done.Visible", var5);
         var0.set("#Step" + var6 + "RingOff.Visible", !var4 && !var5);
         var0.set("#Step" + var6 + "Num.Style.TextColor", var4 ? "#1b1f29" : (var5 ? "#8fd18f" : "#96896c"));
         var0.set("#Step" + var6 + "Name.Style.TextColor", var4 ? "#f3e5c5" : (var5 ? "#beb08c" : "#96896c"));
      }

      var0.set("#HotterOn.Visible", var1.moving);
      var0.set("#HotterOff.Visible", !var1.moving);
      var0.set("#CoolerOn.Visible", var1.moving);
      var0.set("#CoolerOff.Visible", !var1.moving);
   }

   static void stage(UICommandBuilder var0, Model var1) {
      int var2 = var1.beats == null ? 10 : var1.beats;
      boolean var3 = var1.moving;
      boolean var4 = done(var1);
      var0.set("#StageEye.Visible", var3);
      var0.set("#StageNum.Visible", var3);
      var0.set("#StageOf.Visible", var3);
      var0.set("#StageEyeQ.Visible", var4);
      var0.set("#StageBig.Visible", var4);
      var0.set("#BrewTitle.Visible", !var3 && !var4);
      if (var3) {
         var0.set("#StageNum.Text", Integer.toString(var1.played == null ? 0 : var1.played));
         var0.set("#StageOf.Text", "of " + var2);
      } else if (var4) {
         int var5 = quality(var1);
         var0.set("#StageEyeQ.Text", var5 == 2 ? "PERFECT BREW" : (var5 == 1 ? "GREAT BREW" : "GOOD BREW"));
         var0.set("#StageEyeQ.Style.TextColor", var5 == 2 ? "#d6b46a" : (var5 == 1 ? "#8fd18f" : "#beb08c"));
         int var10002 = var1.inside == null ? 0 : var1.inside;
         var0.set("#StageBig.Text", var10002 + " of " + var2);
      }

      var0.set("#CauldronGlow.Visible", anyChosen(var1));
   }

   static void beats(UICommandBuilder var0, Model var1) {
      int var2 = var1.beats == null ? 10 : Math.max(1, Math.min(10, var1.beats));
      boolean var3 = var1.moving || done(var1);

      for(int var4 = 0; var4 < 10; ++var4) {
         boolean var5 = var4 < var1.history.size();
         boolean var6 = var5 && (Boolean)var1.history.get(var4);
         var0.set("#Beat" + var4 + ".Visible", var3 && var4 < var2);
         var0.set("#BeatHit" + var4 + ".Visible", var6);
         var0.set("#BeatMiss" + var4 + ".Visible", var5 && !var6);
      }

      boolean var7 = var1.moving || done(var1);
      tick(var0, "#TickGreat", var7 ? var1.great : null, var2);
      tick(var0, "#TickPerfect", var7 ? var1.perfect : null, var2);
   }

   private static void tick(UICommandBuilder var0, String var1, Integer var2, int var3) {
      boolean var4 = var2 != null && var2 >= 1 && var2 <= var3;
      var0.set(var1 + ".Visible", var4);
      if (var4) {
         double var5 = (double)711.0F;
         var0.setObject(var1 + ".Anchor", anchor((int)Math.round(var5 + (double)(22 * (var2 - 1)) - (double)34.0F), 512, 68, 18));
      }
   }

   static void cards(UICommandBuilder var0, Model var1, Map<String, Integer> var2) {
      boolean var3 = var1.moving && var1.ghostOn && var1.ghost != null && var1.band != null;
      Verdict[] var4 = new Verdict[]{CauldronScreens.Verdict.UNKNOWN, CauldronScreens.Verdict.UNKNOWN, CauldronScreens.Verdict.UNKNOWN};
      boolean[] var5 = new boolean[3];
      if (var3) {
         int var6 = bandWidth(var1.ghost[1]);
         int var7 = bandCentre(var1.ghost[0], var1.ghost[1]);
         int var8 = bandCentre(var1.band[0], var1.band[1]);

         for(int var9 = 0; var9 < 3; ++var9) {
            if (var1.pips[var9] >= 0) {
               int var10 = pipHeat(var1.pips[var9]);
               var4[var9] = verdict(var10, var7, var8, var6);
               var5[var9] = var10 > var7;
            }
         }
      }

      for(int var12 = 0; var12 < 3; ++var12) {
         String var10000 = MOVES[var12];
         String var13 = "#" + var10000;
         boolean var14 = var3 && var4[var12] == CauldronScreens.Verdict.SURE;
         boolean var15 = var3 && var4[var12] == CauldronScreens.Verdict.MISS;
         var0.set(var13 + "Edge.Visible", var14);
         var0.set(var13 + "Glow.Visible", var14);
         var0.set(var13 + "Check.Visible", var14);
         var0.set(var13 + "Dim.Visible", var15);
         var0.set(var13 + "Down.Visible", var15 && var5[var12]);
         var0.set(var13 + "Up.Visible", var15 && !var5[var12]);
         var0.set(PIPS[var12] + " #Ring.Visible", var14);
         var0.set(PIPS[var12] + " #Glow.Visible", var14);
         Integer var16 = (Integer)var2.get(MOVES[var12]);
         if (var16 != null) {
            var10000 = MOVES[var12].equals("Stir") ? "-" : "+";
            String var11 = "Heat " + var10000 + var16;
            var0.set(var13 + "Note.Text", var11);
            var0.set("#Sleep" + MOVES[var12] + "Note.Text", var11);
         }
      }

   }

   static void gauge(UICommandBuilder var0, Model var1, Boolean var2) {
      boolean var3 = var1.moving && var1.ghostOn && var1.ghost != null && var1.band != null;
      var0.set("#Fringe.Visible", var3);

      for(String var7 : new String[]{"#TagWas", "#TagNext", "#TagYou", "#TagWasTick", "#TagNextTick", "#YouPointer"}) {
         var0.set(var7 + ".Visible", var3);
      }

      if (!var3) {
         for(int var17 = 0; var17 < 2; ++var17) {
            var0.set("#ChevUp" + var17 + ".Visible", false);
            var0.set("#ChevDown" + var17 + ".Visible", false);
         }

      } else {
         int var16 = bandWidth(var1.ghost[1]);
         int var18 = bandCentre(var1.ghost[0], var1.ghost[1]);
         int var19 = var16 + 10;
         var0.setObject("#Fringe.Anchor", anchorB(-13, bandBottom(var18, var19) - 10, 122, 3 * var19 + 26));
         int var20 = var1.band[0] + var1.band[1] / 2;
         int var8 = var1.ghost[0] + var1.ghost[1] / 2;
         boolean var9 = var8 > var20 || var8 == var20 && Boolean.TRUE.equals(var2);
         int var10 = Math.abs(var8 - var20);
         int var11 = var10 >= 26 ? 2 : (var10 >= 10 ? 1 : 0);

         for(int var12 = 0; var12 < 2; ++var12) {
            boolean var13 = var12 < var11;
            var0.set("#ChevUp" + var12 + ".Visible", var13 && var9);
            var0.set("#ChevDown" + var12 + ".Visible", var13 && !var9);
            if (var13) {
               int var14 = var20 + (var8 - var20) * (var12 + 1) / (var11 + 1);
               var0.setObject((var9 ? "#ChevUp" : "#ChevDown") + var12 + ".Anchor", anchorB(41, var14 - 4, 14, 8));
            }
         }

         int var21 = var9 ? var1.ghost[0] + var1.ghost[1] : var1.ghost[0];
         int var22 = var9 ? var1.band[0] : var1.band[0] + var1.band[1];
         int var23 = var1.marker == null ? -1 : var1.marker[0] + var1.marker[1] / 2;
         int[] var15 = spread(new int[]{var22, var21, var23 < 0 ? -1000 : var23}, 14);
         var0.setObject("#TagWas.Anchor", anchorB(0, var15[0] - 8, 42, 16));
         var0.setObject("#TagWasTick.Anchor", anchorB(45, var15[0], 19, 1));
         var0.setObject("#TagNext.Anchor", anchorB(0, var15[1] - 8, 42, 16));
         var0.setObject("#TagNextTick.Anchor", anchorB(45, var15[1] - 1, 19, 2));
         var0.set("#TagYou.Visible", var23 >= 0);
         var0.set("#YouPointer.Visible", var23 >= 0);
         if (var23 >= 0) {
            var0.setObject("#TagYou.Anchor", anchorB(0, var15[2] - 8, 42, 16));
            var0.setObject("#YouPointer.Anchor", anchorB(44, var23 - 7, 12, 14));
         }

      }
   }

   static int[] spread(int[] var0, int var1) {
      int var2 = var0.length;
      double[] var3 = new double[var2];
      Integer[] var4 = new Integer[var2];

      for(int var5 = 0; var5 < var2; ++var5) {
         var3[var5] = (double)var0[var5];
         var4[var5] = var5;
      }

      Arrays.sort(var4, (var1x, var2x) -> Double.compare(var3[var1x], var3[var2x]));

      for(int var13 = 0; var13 < 30; ++var13) {
         for(int var6 = 1; var6 < var2; ++var6) {
            int var7 = var4[var6 - 1];
            int var8 = var4[var6];
            if (var0[var7] >= -500 && var0[var8] >= -500) {
               double var9 = var3[var8] - var3[var7];
               if (var9 < (double)var1) {
                  double var11 = ((double)var1 - var9) / (double)2.0F;
                  var3[var7] -= var11;
                  var3[var8] += var11;
               }
            }
         }
      }

      int[] var14 = new int[var2];

      for(int var15 = 0; var15 < var2; ++var15) {
         var14[var15] = (int)Math.round(var3[var15]);
      }

      return var14;
   }

   static void slots(UICommandBuilder var0, Model var1) {
      for(int var2 = 0; var2 < 3; ++var2) {
         var0.set("#SlotGlow" + var2 + ".Visible", var1.slotFilled[var2]);
         var0.set("#SlotLock" + var2 + ".Visible", var1.slotLocked[var2]);
         var0.set("#Slot" + var2 + " #Name.Visible", !var1.slotLocked[var2]);
      }

   }

   static void flask(UICommandBuilder var0, Model var1) {
      var0.set("#NextBox.Visible", !var1.nextDisabled);
      var0.set("#NextOn.Visible", !var1.nextDisabled);
      var0.set("#NextBoxOff.Visible", var1.nextDisabled);
      var0.set("#NextOff.Visible", var1.nextDisabled);
      if (var1.flask != null) {
         Matcher var2 = FLASK.matcher(var1.flask);
         if (var2.find()) {
            int var14 = Integer.parseInt(var2.group(1));
            int var4 = Integer.parseInt(var2.group(2));
            int var5 = Integer.parseInt(var2.group(3));
            int var6 = Integer.parseInt(var2.group(4));
            var0.set("#FlaskTitle.Text", "Flask " + var14 + " of " + var4);
            var0.set("#FlaskCharges.Text", var5 + " / " + var6);
            int var7 = Math.min(8, Math.max(0, var6));
            int var8 = var7 <= 3 ? 18 : Math.max(4, (76 - 4 * (var7 - 1)) / var7);
            int var9 = Math.min(var7, Math.max(0, var5));

            for(int var10 = 0; var10 < 8; ++var10) {
               var0.set("#Charge" + var10 + ".Visible", var10 < var7);
               var0.set("#ChargeOn" + var10 + ".Visible", var10 < var9);
               if (var10 < var7) {
                  var0.setObject("#Charge" + var10 + ".Anchor", anchor(1064 + var10 * (var8 + 4), 216, var8, 8));
               }
            }

            int var15 = Math.min(8, Math.max(1, var4));
            int var11 = 1080 - (var15 - 1) * 7;

            for(int var12 = 0; var12 < 8; ++var12) {
               var0.set("#Dot" + var12 + ".Visible", var12 < var15);
               var0.set("#DotOn" + var12 + ".Visible", var12 == Math.min(var15, var14) - 1);
               if (var12 < var15) {
                  var0.setObject("#Dot" + var12 + ".Anchor", anchor(var11 + var12 * 14 - 4, 254, 8, 8));
               }
            }

         } else {
            var0.set("#FlaskTitle.Text", var1.flask.trim());
            var0.set("#FlaskCharges.Text", "");

            for(int var3 = 0; var3 < 8; ++var3) {
               var0.set("#Charge" + var3 + ".Visible", false);
            }

            for(int var13 = 0; var13 < 8; ++var13) {
               var0.set("#Dot" + var13 + ".Visible", false);
            }

         }
      }
   }

   static void ladder(UICommandBuilder var0, Model var1) {
      int var2 = quality(var1);
      String[] var3 = new String[]{"Good", "Great", "Perfect"};
      String[] var4 = new String[]{"#beb08c", "#8fd18f", "#d6b46a"};

      for(int var5 = 0; var5 < 3; ++var5) {
         boolean var6 = var5 <= var2;
         var0.set("#Lad" + var3[var5] + "Off.Visible", !var6);
         var0.set("#Lad" + var3[var5] + ".Visible", var6 && var5 != var2);
         var0.set("#Lad" + var3[var5] + "Big.Visible", var5 == var2);
         var0.set("#Lad" + var3[var5] + "Word.Style.TextColor", var6 ? var4[var5] : "#96896c");
      }

      var0.set("#LadLineA.Visible", var2 >= 1);
      var0.set("#LadLineB.Visible", var2 >= 2);
      if (var1.great != null) {
         var0.set("#LadGreatSub.Text", var1.great + "+ in band");
      }

      if (var1.perfect != null) {
         var0.set("#LadPerfectSub.Text", var1.perfect + "+ in band");
      }

   }

   static void fill(UICommandBuilder var0, Model var1) {
      int var2 = quality(var1);
      boolean var3 = done(var1) && var2 >= 1 && !var1.fillDisabled;
      boolean var4 = var3 && var1.duration != null && var1.restore != null;
      var0.set("#FillBeige.Visible", var3);
      var0.set("#FillGhost.Visible", !var3 && !var1.fillDisabled);
      var0.set("#FillOff.Visible", var1.fillDisabled);
      var0.set("#FillText.Style.TextColor", var3 ? "#1b1f29" : (var1.fillDisabled ? "#6d6658" : "#f3e5c5"));
      var0.set("#Bullets.Visible", var4);
      var0.set("#FillNote.Visible", !var4);
      if (var4) {
         var0.set("#Bullet1.Text", var1.duration + "% longer effects");
         var0.set("#Bullet2.Text", var1.restore + "% stronger restores");
      }

      boolean var5 = var1.flask != null && var1.flask.matches("(?s).*\\|\\s*[1-9]\\d*\\s*/.*");
      String var6 = var3 ? (var2 == 2 ? "Bottles a Perfect potion." : "Bottles a Great potion.") : (var5 ? "Flask is full" : "");
      var0.set("#FillShort.Text", var6);
      var0.set("#FillShort.Style.TextColor", var3 ? (var2 == 2 ? "#d6b46a" : "#8fd18f") : "#96896c");
      if (var1.cost != null) {
         Matcher var7 = COST.matcher(var1.cost);
         if (var7.find()) {
            boolean var8 = var1.cost.toLowerCase(Locale.ROOT).contains("town");
            String var10002 = var7.group(1);
            var0.set("#Cost.Text", "A full flask uses " + var10002 + " of each chosen ingredient, from your bag" + (var8 ? " first, then town stock" : "") + ". Nothing is spent until you bottle.");
         }
      }

   }

   static void upgrades(UICommandBuilder var0, Model var1) {
      if (var1.upgradeInfo != null) {
         Matcher var2 = UPGRADE.matcher(var1.upgradeInfo.trim());
         if (var2.find()) {
            var0.set("#UpNext.Text", "Next: " + var2.group(1) + " charges");
            String var10002 = var2.group(3).trim();
            var0.set("#UpNeeds.Text", var10002 + " · Mastery " + var2.group(2));
         } else {
            var0.set("#UpNext.Text", var1.upgradeInfo.trim());
            var0.set("#UpNeeds.Text", "");
         }

      }
   }

   static void ingredients(UICommandBuilder var0, Model var1, Map<Integer, Row> var2, boolean var3) {
      int var4 = 0;
      int var5 = 0;

      for(int var6 = 0; var6 < 3; ++var6) {
         if (var1.slotFilled[var6]) {
            ++var4;
         }

         if (!var1.slotLocked[var6]) {
            ++var5;
         }
      }

      for(var var7 : var2.entrySet()) {
         String var8 = "#Ingredients[" + String.valueOf(var7.getKey()) + "]";
         Row var9 = (Row)var7.getValue();
         if (var9.name != null) {
            var0.set(var8 + " #Name.Text", shortName(var9.name));
         }

         boolean var10 = var9.issue != null && var9.issue.startsWith("All ingredient slots");
         boolean var11 = var9.issue != null && NEED.matcher(var9.issue).matches();
         var0.set(var8 + " #Name.Style.TextColor", var9.mark ? "#f3e5c5" : (var9.disabled ? "#96896c" : "#e6dcc0"));
         if (var11) {
            Matcher var12 = NEED.matcher(var9.issue);
            var12.matches();
            String var10001 = var8 + " #Count.Text";
            String var10002 = var12.group(1);
            var0.set(var10001, "Need " + var10002 + ", have " + var12.group(2));
            var0.set(var8 + " #Count.Style.TextColor", "#e8a0a0");
         } else if (var9.count != null) {
            Matcher var17 = BAG.matcher(var9.count);
            if (var17.matches()) {
               String var19 = var8 + " #Count.Text";
               String var20 = var17.group(1);
               var0.set(var19, "Bag " + var20 + (var17.group(2) == null ? "" : " · Town " + var17.group(2)));
            }

            var0.set(var8 + " #Count.Style.TextColor", var9.mark ? "#beb08c" : "#96896c");
         } else if (var10) {
            var0.set(var8 + " #Count.Text", "");
         }

         var0.set(var8 + " #IconDim.Visible", var9.disabled && !var9.mark);
         boolean var18 = var9.property != null && !var9.property.isBlank() && !var9.property.trim().equals("Unknown property. Brew to discover.");
         if (var9.property != null) {
            var0.set(var8 + " #PropOn.Visible", var18);
            var0.set(var8 + " #PropOff.Visible", !var18);
            String var13 = var18 ? var9.property.trim() : "Property unknown. Brew with it to find out.";
            if (var9.tooltip != null && !var9.tooltip.isBlank()) {
               var13 = var13 + "\n" + var9.tooltip;
            }

            var0.set(var8 + ".TooltipText", var13);
         }
      }

      if (var3) {
         int var15 = var2.size();
         var0.append("#Ingredients", "Aetherhaven/AlchemyIngredientFooter_Walk.ui");
         String var16 = var4 >= var5 && var5 > 0 ? "Slots are full: take one out to swap." : (var5 < 3 ? "A better laboratory adds more slots." : "");
         var0.set("#Ingredients[" + var15 + "] #FootText.Text", var16);
      }

   }

   static String shortName(String var0) {
      String var1 = var0.trim();
      if (var1.length() >= 18) {
         var1 = var1.replace(" Mushroom", "");
      }

      if (var1.length() >= 19) {
         var1 = var1.replace(" Common", "");
      }

      return var1;
   }

   static Anchor anchor(int var0, int var1, int var2, int var3) {
      Anchor var4 = new Anchor();
      var4.setLeft(Value.of(var0));
      var4.setTop(Value.of(var1));
      var4.setWidth(Value.of(var2));
      var4.setHeight(Value.of(var3));
      return var4;
   }

   static Anchor anchorB(int var0, int var1, int var2, int var3) {
      Anchor var4 = new Anchor();
      var4.setLeft(Value.of(var0));
      var4.setBottom(Value.of(var1));
      var4.setWidth(Value.of(var2));
      var4.setHeight(Value.of(var3));
      return var4;
   }

   static final class Row {
      String name;
      String count;
      String issue;
      String property;
      String tooltip;
      boolean mark;
      boolean disabled;
   }

   static final class Model {
      String summary;
      String flask;
      String title;
      String titleText;
      String fillNote;
      String upgradeInfo;
      String cost;
      Integer played;
      Integer inside;
      Integer beats;
      Integer great;
      Integer perfect;
      Integer duration;
      Integer restore;
      boolean moving;
      boolean startRow;
      boolean again;
      boolean bannerGreat;
      boolean bannerPerfect;
      boolean ghostOn;
      boolean nextDisabled = true;
      boolean fillDisabled = true;
      int[] ghost;
      int[] band;
      int[] marker;
      final int[] pips = new int[]{-1, -1, -1};
      final List<Boolean> history = new ArrayList<>();
      int lastInside;
      final boolean[] slotFilled = new boolean[3];
      final boolean[] slotLocked = new boolean[3];
   }

   static enum Verdict {
      SURE,
      MAYBE,
      MISS,
      UNKNOWN;
   }
}
