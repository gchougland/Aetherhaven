package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DialogueAnim {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final int PANEL_H = 390;
   static final int TOP_H = 110;
   static final int LAYERS = 16;
   static final int FULL_W = 1300;
   /**
    * Width the villager's line may use, in UI units: #DialogueLeftColumn is 600 wide in DialoguePage_Cinematic.ui and
    * #TextBlock pads it by 2 on each side (596). A little is kept back because the game's letters can come out a hair
    * wider than DialogueWords measures them. Breaking lines wider than the column made the game wrap each of them a
    * second time, so a four-line page became seven or eight lines and its end fell below the screen.
    */
   static final int TEXT_WIDTH = 588;
   private static final String TM = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask";
   private static final String MB = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask #MaskBelow";
   private static final String ML = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask #MaskLine";
   private static final String SIDE = "#DialoguePanel #DialogueFill #AWSideRule";
   private static final String CMP = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #CM";
   private static final String ROOT = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot";
   private static final String SCROLL = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll";
   private static final long NEVER = 2305843009213693951L;
   private static final Pattern RAW = Pattern.compile("\"rawText\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
   private static final Pattern MID = Pattern.compile("\"messageId\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
   private static final Map<UUID, A> STATES = new ConcurrentHashMap<>();
   private static ScheduledFuture<?> driver;
   private static volatile boolean broken;
   private static final Map<UUID, Long> BROKEN_FOR = new ConcurrentHashMap<>();
   private static final long RETRY_MS = 60000L;
   static final String HIDDEN = "#05070a";
   private static final long PAGE_GUARD_NS = 250000000L;
   private static int dbgCount;

   private static boolean brokenFor(PlayerRef var0) {
      if (var0 == null) {
         return false;
      } else {
         Long var1 = (Long)BROKEN_FOR.get(var0.getUuid());
         if (var1 == null) {
            return false;
         } else if (System.currentTimeMillis() - var1 >= 60000L) {
            BROKEN_FOR.remove(var0.getUuid());
            return false;
         } else {
            return true;
         }
      }
   }

   private static void breakFor(UUID var0) {
      if (var0 != null) {
         BROKEN_FOR.put(var0, System.currentTimeMillis());
      }

   }

   private DialogueAnim() {
   }

   /** The configured break width, never wider than the text column (0 = let the game wrap). */
   static int wrapWidth(int configured) {
      return configured <= 0 ? 0 : Math.min(configured, TEXT_WIDTH);
   }

   private static Anchor anchor(Integer var0, Integer var1, Integer var2, Integer var3, Integer var4) {
      Anchor var5 = new Anchor();
      if (var0 != null) {
         var5.setLeft(Value.of(var0));
      }

      if (var1 != null) {
         var5.setRight(Value.of(var1));
      }

      if (var2 != null) {
         var5.setTop(Value.of(var2));
      }

      if (var3 != null) {
         var5.setBottom(Value.of(var3));
      }

      if (var4 != null) {
         var5.setHeight(Value.of(var4));
      }

      return var5;
   }

   private static Anchor panel(int var0) {
      return anchor(0, 0, (Integer)null, var0, 390);
   }

   private static Anchor panel(int var0, int var1) {
      return anchor(0, 0, (Integer)null, var0, var1);
   }

   private static Anchor topBar(int var0) {
      return anchor(0, 0, var0, (Integer)null, 110);
   }

   private static Anchor lineMask(int var0, int var1, int var2) {
      return anchor(var0, 0, var1 * var2, (Integer)null, var2);
   }

   private static Anchor below(int var0, int var1) {
      return anchor(0, 0, (var0 + 1) * var1, 0, (Integer)null);
   }

   private static int textLength(CustomUICommand var0) {
      try {
         String var1 = var0.data != null && !var0.data.isEmpty() ? var0.data : var0.text;
         if (var1 == null) {
            return 0;
         } else {
            int var2 = 0;

            for(Matcher var3 = RAW.matcher(var1); var3.find(); var2 += var3.group(1).length()) {
            }

            Matcher var6 = MID.matcher(var1);

            while(var6.find()) {
               String var4 = I18nModule.get().getMessage("en-US", var6.group(1));
               if (var4 != null) {
                  var2 += var4.length();
               }
            }

            return var2;
         }
      } catch (Throwable var5) {
         return 0;
      }
   }

   private static boolean exactPage(CustomUICommand var0) {
      return isPage(var0.text) || isPage(var0.data);
   }

   private static boolean isPage(String var0) {
      if (var0 == null) {
         return false;
      } else {
         String var1 = var0.trim();
         return var1.equals("Aetherhaven/DialoguePage.ui") || var1.equals("Aetherhaven/DialoguePage_Cinematic.ui");
      }
   }

   private static boolean mentions(CustomUICommand var0, String var1) {
      return var0.selector != null && var0.selector.contains(var1) || var0.data != null && var0.data.contains(var1) || var0.text != null && var0.text.contains(var1);
   }

   private static PatchStyle sideRule(int var0) {
      return (new PatchStyle(Value.of("Aetherhaven/AetherWalk/RuleV.png"))).setColor(Value.of(DialogueFx.mix("#05070a", "#ffffff", (double)Math.max(0, Math.min(16, var0)) / (double)16.0F)));
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      try {
         if (!broken && !brokenFor(var0) && var1 instanceof CustomPage var2) {
            if (var2.commands != null) {
               Config var3 = AetherhavenWalkPlugin.config();
               if (!var3.dialogueAnim || !Switches.diamond(var0)) {
                  return false;
               }

               boolean var4 = false;
               int var5 = 0;
               CustomUICommand var6 = null;
               Boolean var7 = null;
               int var8 = 0;
               ArrayList<CustomUICommand> var9 = new ArrayList<>();

               for(CustomUICommand var13 : var2.commands) {
                  if (var13 != null) {
                     if (var13.selector != null && var13.type == CustomUICommandType.Set) {
                        if (var13.selector.endsWith("#HeartSlots.TooltipText")) {
                           var7 = Boolean.TRUE;
                        } else if (var13.selector.endsWith("#HeartSlots.Visible") && var13.data != null && var13.data.contains("false")) {
                           var7 = Boolean.FALSE;
                        }
                     }

                     if (var13.type != CustomUICommandType.Append || var13.text == null || !"Aetherhaven/DialogueChoiceRow.ui".equals(var13.text.trim()) && !"Aetherhaven/DialogueChoiceRowWithItems.ui".equals(var13.text.trim())) {
                        if (var13.type == CustomUICommandType.Set && var13.selector != null && (var13.selector.startsWith("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[0] ") || var13.selector.startsWith("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[0]."))) {
                           var9.add(new CustomUICommand(var13));
                        }
                     } else {
                        ++var8;
                     }

                     if (var13.type == CustomUICommandType.Append && exactPage(var13)) {
                        var4 = true;
                     } else if (var13.type == CustomUICommandType.Set && var13.selector != null && var13.selector.endsWith("#BodyText.TextSpans")) {
                        var5 = textLength(var13);
                        var6 = var13;
                     }
                  }
               }

               if (!var4) {
                  return false;
               }

               UUID var33 = var0.getUuid();
               long var34 = System.nanoTime();
               A var35 = (A)STATES.get(var33);
               boolean var14 = var35 == null || var34 - var35.touchedNs > 5000000000L;
               A var15 = new A();
               var15.startNs = var34;
               var15.panelH = DialogueStyle.panelHeight(var33);
               var15.touchedNs = var34;
               var15.intro = var14;
               var15.barMs = Math.max(1L, var3.dialogueBarMs);
               var15.wipeStartMs = var14 ? (long)((double)var15.barMs * 0.7) : 0L;
               int var16 = var5 > 0 ? var5 : 70;
               var15.lineH = Math.max(12, var3.dialogueLineHeight);
               int var17 = Math.max(30, var3.dialogueCharsPerLine);
               var15.rows = Math.max(1, Math.min(8, (var16 + var17 - 1) / var17));
               var15.rowDist = new int[var15.rows];
               var15.rowStartMs = new long[var15.rows + 1];
               double var18 = Math.max((double)100.0F, var3.dialogueTextSpeed);
               long var20 = var15.wipeStartMs;

               for(int var22 = 0; var22 < var15.rows; ++var22) {
                  int var23 = 1300;
                  if (var15.rows == 1) {
                     var23 = Math.max(360, Math.min(1300, (int)((double)var16 * (double)10.5F * 1.2) + 80));
                  }

                  var15.rowDist[var22] = var23;
                  var15.rowStartMs[var22] = var20;
                  var20 += Math.max(150L, (long)((double)var23 * (double)1000.0F / var18));
               }

               var15.rowStartMs[var15.rows] = var20;
               var15.wipeMs = var20 - var15.wipeStartMs;
               var15.fadeMs = Math.max(1L, var3.dialogueChoiceFadeMs);
               var15.choiceStartMs = var15.wipeStartMs + var15.wipeMs + 60L;
               if (var6 != null && var6.data != null && var3.dialogueLetters && "cinematic".equals(DialogueStyle.style(var33))) {
                  String var36 = var6.data.contains("gift.confirmBody") ? "Oh, is that for me?" : DialogueWords.plain(var6.data, var0.getLanguage());
                  if (var36 != null && !var36.isEmpty()) {
                     var15.letters = true;
                     var15.kinds = DialogueWords.kinds(var36);
                     boolean var38 = var7 != null ? var7 : DialogueStyle.heartShown(var33);
                     int var24 = wrapWidth(var3.dialogueWrapWidth);
                     if (var24 > 0 && var38) {
                        var24 = Math.max(200, var24 - 64);
                     }

                     boolean var25 = false;

                     for(CustomUICommand var27 : var9) {
                        if (var27.selector.endsWith(" #Text.TextSpans")) {
                           var25 = true;
                        }
                     }

                     if (!var6.data.contains("gift.confirmBody") && var3.dialoguePageLines > 0 && var8 > 0 && var25) {
                        int[][] var42 = DialogueWords.paginate(var36, var24, var3.dialoguePageLines);
                        boolean var44 = false;

                        for(CustomUICommand var31 : var2.commands) {
                           if (var31 != null && var31.type == CustomUICommandType.Set && var31.selector != null && var31.data != null && var31.selector.endsWith("#Text.TextSpans") && (var31.data.contains("gift.confirmYes") || var31.data.contains("dialogue.gift.offer"))) {
                              var44 = true;
                           }
                        }

                        if (var42.length <= 1 && !var44) {
                           var36 = DialogueWords.wrap(var36, var24);
                           var15.pageText = new String[]{var36};
                           var15.pageKinds = new int[][]{var15.kinds};
                        }

                        if (var42.length > 1) {
                           var15.pageText = new String[var42.length];
                           var15.pageKinds = new int[var42.length][];

                           for(int var45 = 0; var45 < var42.length; ++var45) {
                              var15.pageText[var45] = DialogueWords.wrap(var36.substring(var42[var45][0], var42[var45][1]), var24);
                              var15.pageKinds[var45] = Arrays.copyOfRange(var15.kinds, var42[var45][0], var42[var45][1]);
                           }

                           var36 = var15.pageText[0];
                           var15.kinds = var15.pageKinds[0];
                        }
                     }

                     if (var15.pageText == null) {
                        var36 = DialogueWords.wrap(var36, var24);
                     }

                     var15.times = letterTimes(var36, Math.max(5L, var3.dialogueLetterMs));
                     var15.text = var36;
                     var15.bodySel = var6.selector;
                     var15.lastX = -1;
                     UICommandBuilder var43 = new UICommandBuilder();
                     var43.set(var6.selector, DialogueWords.render(var36, var15.kinds, 0, "#05070a"));
                     var6.data = var43.getCommands()[0].data;
                     var15.choiceStartMs = var15.pageText != null && var15.pageText.length > 1 ? 2305843009213693951L : var15.wipeStartMs + var15.times[var36.length() - 1] + 120L;
                  }
               }

               var15.who = var0;
               STATES.put(var33, var15);
               boolean var10001 = var15.letters;
               dbg(var0, "dialogue built: letters=" + var10001 + " pages=" + (var15.pageText == null ? 1 : var15.pageText.length) + " rows=" + var8);
               UICommandBuilder var37 = new UICommandBuilder();
               if (var14) {
                  var37.setObject("#DialoguePanel.Anchor", panel(-var15.panelH, var15.panelH));
                  var37.setObject("#TopBar.Anchor", topBar(-110));
               }

               if (!var15.letters) {
                  var37.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask.Visible", true);
                  var37.setObject("#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask #MaskLine.Anchor", lineMask(0, 0, var15.lineH));
                  var37.setObject("#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask #MaskBelow.Anchor", below(0, var15.lineH));
               }

               for(int var39 = 1; var39 <= 16; ++var39) {
                  var37.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #CM" + var39 + ".Visible", true);
               }

               if (var15.pageText != null && !var9.isEmpty()) {
                  var15.row0 = var9;
                  var15.rowCount = var8;
                  var15.contRow = 0;
                  continueRow(var37, var9, var8, " ");
               }

               var15.side = "cinematic".equals(DialogueStyle.style(var33));
               if (var15.side) {
                  var37.setObject("#DialoguePanel #DialogueFill #AWSideRule.Background", sideRule(0));
               }

               CustomUICommand[] var40 = var37.getCommands();
               CustomUICommand[] var41 = new CustomUICommand[var2.commands.length + var40.length];
               System.arraycopy(var2.commands, 0, var41, 0, var2.commands.length);
               System.arraycopy(var40, 0, var41, var2.commands.length, var40.length);
               var2.commands = var41;
               return false;
            }
         }

         return false;
      } catch (Throwable var32) {
         breakFor(var0 == null ? null : var0.getUuid());
         ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var32)).log("[Aetherfolk] dialogue entrance switched off for this player for a minute (the dialogue shows normally): " + String.valueOf(var32));
         return false;
      }
   }

   static void drop(UUID var0) {
      STATES.remove(var0);
      BROKEN_FOR.remove(var0);
   }

   static synchronized void start() {
      if (driver == null) {
         driver = HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(DialogueAnim::pump, 500L, 16L, TimeUnit.MILLISECONDS);
      }

   }

   static synchronized void stop() {
      if (driver != null) {
         driver.cancel(false);
      }

      driver = null;
   }

   static void tick(UUID var0, CustomUIPage var1, PageManager var2) {
      A var3 = (A)STATES.get(var0);
      if (var3 != null) {
         var3.touchedNs = System.nanoTime();
         var3.page = var1;
         var3.pm = var2;
      }

   }

   private static void send(A var0, UICommandBuilder var1) {
      send(var0, var1, (CustomUICommand[])null);
   }

   private static void send(A var0, UICommandBuilder var1, CustomUICommand[] var2) {
      PageManager var3 = var0.pm;
      CustomUIPage var4 = var0.page;
      CustomPageLifetime var5 = var4.getLifetime();
      CustomUICommand[] var6 = var1.getCommands();
      if (var2 != null && var2.length > 0) {
         CustomUICommand[] var7 = new CustomUICommand[var6.length + var2.length];
         System.arraycopy(var6, 0, var7, 0, var6.length);
         System.arraycopy(var2, 0, var7, var6.length, var2.length);
         var6 = var7;
      }

      var3.updateLegacyCustomPage(new CustomPage(var4.getClass().getName(), false, false, var5, var6, UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
   }

   private static void contLabel(UICommandBuilder var0, A var1, String var2) {
      var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[0] #Text.TextSpans", Message.raw(var2));
   }

   private static void continueRow(UICommandBuilder var0, List<CustomUICommand> var1, int var2, String var3) {
      var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[0] #Text.TextSpans", Message.raw(var3));
      var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[0].Disabled", false);

      for(CustomUICommand var5 : var1) {
         if (var5.selector.endsWith(".Visible") && (var5.selector.contains("#ChoiceIcon") || var5.selector.contains("#ItemRequirementsPanel") || var5.selector.contains("#RequirementItems"))) {
            var0.set(var5.selector, false);
         }
      }

      for(int var6 = 1; var6 < var2; ++var6) {
         var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var6 + "].Visible", false);
      }

   }

   private static CustomUICommand[] realChoices(A var0) {
      ArrayList<CustomUICommand> var1 = new ArrayList<>();
      if (var0.row0 != null) {
         for(CustomUICommand var3 : var0.row0) {
            var1.add(new CustomUICommand(var3));
         }
      }

      UICommandBuilder var7 = new UICommandBuilder();

      for(int var8 = 1; var8 < var0.rowCount; ++var8) {
         var7.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var8 + "].Visible", true);
      }

      for(CustomUICommand var6 : var7.getCommands()) {
         var1.add(var6);
      }

      return (CustomUICommand[])var1.toArray(new CustomUICommand[0]);
   }

   private static void masks(UICommandBuilder var0, boolean var1) {
      for(int var2 = 1; var2 <= 16; ++var2) {
         var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #CM" + var2 + ".Visible", var1);
      }

   }

   private static double clamp01(double var0) {
      return var0 < (double)0.0F ? (double)0.0F : (var0 > (double)1.0F ? (double)1.0F : var0);
   }

   private static void pump() {
      try {
         if (broken) {
            return;
         }

         for(A var1 : STATES.values()) {
            if (!var1.done && !brokenFor(var1.who)) {
               try {
                  step(var1);
               } catch (Throwable var6) {
                  var1.done = true;
                  breakFor(var1.who == null ? null : var1.who.getUuid());
                  dbg(var1.who, "ERROR in the paging code: " + String.valueOf(var6));
                  ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var6)).log("[Aetherfolk] dialogue entrance stopped (the dialogue shows as it is): " + String.valueOf(var6));

                  try {
                     if (var1.pm != null && var1.page != null) {
                        UICommandBuilder var3 = new UICommandBuilder();
                        var3.setObject("#DialoguePanel.Anchor", panel(0, var1.panelH));
                        var3.setObject("#TopBar.Anchor", topBar(0));
                        var3.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask.Visible", false);

                        for(int var4 = 1; var4 <= 16; ++var4) {
                           var3.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #CM" + var4 + ".Visible", false);
                        }

                        if (var1.side) {
                           var3.setObject("#DialoguePanel #DialogueFill #AWSideRule.Background", sideRule(16));
                        }

                        send(var1, var3, var1.pageText != null && var1.contRow >= 0 ? realChoices(var1) : null);
                     }
                  } catch (Throwable var5) {
                  }
               }
            }
         }
      } catch (Throwable var7) {
      }

   }

   private static void step(A var0) {
      CustomUIPage var1 = var0.page;
      PageManager var2 = var0.pm;
      if (var1 != null && var2 != null) {
         if (var2.getCustomPage() != var1) {
            var0.done = true;
         } else {
            boolean var3 = false;
            if (var0.advance) {
               var0.advance = false;
               var3 = nextPage(var0);
            }

            long var4 = (System.nanoTime() - var0.startNs) / 1000000L;
            UICommandBuilder var6 = new UICommandBuilder();
            boolean var7 = false;
            CustomUICommand[] var8 = null;
            if (var3) {
               masks(var6, true);
               contLabel(var6, var0, " ");
               if (var0.side) {
                  var6.setObject("#DialoguePanel #DialogueFill #AWSideRule.Background", sideRule(0));
               }

               var7 = true;
            }

            if (var0.intro) {
               double var9 = clamp01((double)var4 / (double)var0.barMs);
               double var11 = (double)1.0F - Math.pow((double)1.0F - var9, (double)3.0F);
               int var13 = -((int)Math.round((double)var0.panelH * ((double)1.0F - var11)));
               if (var13 != var0.lastBar) {
                  var0.lastBar = var13;
                  var6.setObject("#DialoguePanel.Anchor", panel(var13, var0.panelH));
                  var6.setObject("#TopBar.Anchor", topBar(-((int)Math.round((double)110.0F * ((double)1.0F - var11)))));
                  var7 = true;
               }
            }

            if (var4 >= var0.wipeStartMs && var0.lastX != -1) {
               if (var4 >= var0.rowStartMs[var0.rows]) {
                  var6.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask.Visible", false);
                  var0.lastX = -1;
                  var7 = true;
               } else {
                  int var14;
                  for(var14 = 0; var14 + 1 < var0.rows && var4 >= var0.rowStartMs[var14 + 1]; ++var14) {
                  }

                  double var10 = clamp01((double)(var4 - var0.rowStartMs[var14]) / (double)(var0.rowStartMs[var14 + 1] - var0.rowStartMs[var14]));
                  int var12 = (int)((double)var0.rowDist[var14] * var10);
                  if (var12 != var0.lastX || var14 != var0.lastRow) {
                     if (var14 != var0.lastRow) {
                        var6.setObject("#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask #MaskBelow.Anchor", below(var14, var0.lineH));
                     }

                     var0.lastX = var12;
                     var0.lastRow = var14;
                     var6.setObject("#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #TextMask #MaskLine.Anchor", lineMask(var12, var14, var0.lineH));
                     var7 = true;
                  }
               }
            }

            if (var0.letters && !var0.typed && var4 >= var0.wipeStartMs) {
               long var15 = var4 - var0.wipeStartMs;

               int var18;
               for(var18 = 0; var18 < var0.times.length && var0.times[var18] <= var15; ++var18) {
               }

               if (AetherhavenWalkPlugin.config().dialogueWholeWords) {
                  var18 = wordStart(var0.text, var18);
               }

               if (var0.skip) {
                  var18 = var0.text.length();
                  if (var0.pageText == null || var0.pg >= var0.pageText.length - 1) {
                     var0.choiceStartMs = Math.min(var0.choiceStartMs, var4);
                  }
               }

               if (var18 != var0.lastN) {
                  var0.lastN = var18;
                  var6.set(var0.bodySel, DialogueWords.render(var0.text, var0.kinds, var18, "#05070a"));
                  var7 = true;
                  if (var18 >= var0.text.length()) {
                     var0.typed = true;
                  }
               }
            }

            if (var0.typed && var0.pageText != null && var0.pg < var0.pageText.length - 1 && !var0.contShown) {
               var0.contShown = true;
               masks(var6, false);
               contLabel(var6, var0, "Continue");
               if (var0.side) {
                  var6.setObject("#DialoguePanel #DialogueFill #AWSideRule.Background", sideRule(16));
               }

               var7 = true;
            }

            if (var4 >= var0.choiceStartMs) {
               if (var0.pageText != null && !var0.choicesLive) {
                  var0.choicesLive = true;
                  var0.swapNs = System.nanoTime();
                  var8 = realChoices(var0);
                  var7 = true;
               }

               int var16 = (int)Math.floor(clamp01((double)(var4 - var0.choiceStartMs) / (double)var0.fadeMs) * (double)16.0F + 1.0E-9);
               if (var16 != var0.lastK) {
                  for(int var17 = 16; var17 > 16 - var16 && var17 >= 1; --var17) {
                     var6.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #CM" + var17 + ".Visible", false);
                  }

                  var0.lastK = var16;
                  if (var0.side) {
                     var6.setObject("#DialoguePanel #DialogueFill #AWSideRule.Background", sideRule(var16));
                  }

                  var7 = true;
               }

               if (var16 >= 16 && var0.lastX == -1 && (!var0.letters || var0.typed)) {
                  var0.done = true;
               }
            }

            if (var7) {
               send(var0, var6, var8);
            }
         }
      }

   }

   static long[] letterTimes(String var0, long var1) {
      long[] var3 = new long[var0.length()];
      long var4 = 0L;

      for(int var6 = 0; var6 < var0.length(); ++var6) {
         char var7 = var0.charAt(var6);
         var4 += var7 == ' ' ? var1 / 2L : var1;
         var3[var6] = var4;
         boolean var8 = var6 == var0.length() - 1;
         if (!var8) {
            char var9 = var0.charAt(var6 + 1);
            double var10 = (double)var1 / (double)30.0F;
            if (var7 == 8230) {
               var4 += (long)((double)420.0F * var10);
            } else if (var7 != '.' && var7 != '!' && var7 != '?' || var9 != ' ' && var9 != '"' && var9 != '\'') {
               if ((var7 == ',' || var7 == ';' || var7 == ':') && var9 == ' ') {
                  var4 += (long)((double)170.0F * var10);
               }
            } else {
               var4 += (long)((double)320.0F * var10);
            }
         }
      }

      return var3;
   }

   static boolean skip(UUID var0) {
      A var1 = (A)STATES.get(var0);
      if (var1 != null && var1.letters && !var1.done) {
         if (!var1.typed) {
            if (System.nanoTime() - var1.pageNs < 250000000L && var1.pg > 0) {
               return true;
            } else {
               var1.skip = true;
               return true;
            }
         } else if (var1.pageText != null && var1.pg < var1.pageText.length - 1) {
            if (System.nanoTime() - var1.pageNs < 250000000L) {
               return true;
            } else {
               var1.advance = true;
               return true;
            }
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   static boolean dbgOn() {
      try {
         return AetherhavenWalkPlugin.config().debug;
      } catch (Throwable var1) {
         return false;
      }
   }

   static void dbg(PlayerRef var0, String var1) {
      if (dbgOn() && var0 != null && dbgCount < 60) {
         ++dbgCount;

         try {
            ((HytaleLogger.Api)LOG.atInfo()).log("[dbg] " + var1);
         } catch (Throwable var3) {
         }

      }
   }

   static boolean has(UUID var0) {
      return STATES.get(var0) != null;
   }

   static String describe(UUID var0) {
      A var1 = (A)STATES.get(var0);
      if (var1 == null) {
         return "no state";
      } else {
         boolean var10000 = var1.letters;
         return "letters=" + var10000 + " typed=" + var1.typed + " done=" + var1.done + " pg=" + var1.pg + "/" + (var1.pageText == null ? 0 : var1.pageText.length) + " choicesLive=" + var1.choicesLive + " contShown=" + var1.contShown + " paging=" + paging(var0);
      }
   }

   static boolean catchClick(PlayerRef var0, UUID var1) {
      A var2 = (A)STATES.get(var1);
      if (var2 != null && var2.letters && var2.pageText != null && var2.contRow >= 0) {
         if (var2.done && !var2.choicesLive) {
            return false;
         } else if (!var2.choicesLive) {
            if (var2.typed && var2.pg < var2.pageText.length - 1) {
               DialogueSound.play(var0, "AetherWalk_Dialogue_Pick");
            }

            skip(var1);
            return true;
         } else {
            return System.nanoTime() - var2.swapNs < 500000000L;
         }
      } else {
         return false;
      }
   }

   static boolean paging(UUID var0) {
      A var1 = (A)STATES.get(var0);
      return var1 != null && var1.letters && !var1.done && var1.pageText != null && var1.pg < var1.pageText.length - 1;
   }

   private static boolean nextPage(A var0) {
      if (var0.pageText != null && var0.pg < var0.pageText.length - 1) {
         ++var0.pg;
         int var10001 = var0.pg + 1;
         dbg(var0.who, "turning to page " + var10001 + "/" + var0.pageText.length);
         var0.text = var0.pageText[var0.pg];
         var0.kinds = var0.pageKinds[var0.pg];
         var0.times = letterTimes(var0.text, Math.max(5L, AetherhavenWalkPlugin.config().dialogueLetterMs));
         var0.startNs = System.nanoTime();
         var0.pageNs = var0.startNs;
         var0.intro = false;
         var0.wipeStartMs = 0L;
         var0.lastN = -1;
         var0.typed = false;
         var0.skip = false;
         var0.contShown = false;
         var0.choiceStartMs = var0.pg == var0.pageText.length - 1 ? var0.times[var0.text.length() - 1] + 120L : 2305843009213693951L;
         return true;
      } else {
         return false;
      }
   }

   static int wordStart(String var0, int var1) {
      if (var0 != null && var1 > 0 && var1 < var0.length()) {
         while(var1 > 0 && !Character.isWhitespace(var0.charAt(var1 - 1)) && !Character.isWhitespace(var0.charAt(var1))) {
            --var1;
         }

         return var1;
      } else {
         return var1;
      }
   }

   private static final class A {
      volatile boolean skip;
      volatile boolean advance;
      PlayerRef who;
      List<CustomUICommand> row0;
      int rowCount;
      int contRow = -1;
      boolean choicesLive;
      long swapNs;
      String[] pageText;
      int[][] pageKinds;
      int pg;
      boolean contShown;
      long pageNs = System.nanoTime();
      boolean letters;
      boolean typed;
      String text;
      int[] kinds;
      long[] times;
      String bodySel;
      int lastN = -1;
      int panelH = 390;
      boolean side;
      long startNs;
      volatile long touchedNs;
      boolean intro;
      volatile boolean done;
      long barMs;
      long wipeStartMs;
      long wipeMs;
      long choiceStartMs;
      long fadeMs;
      int rows;
      int lineH;
      int[] rowDist;
      long[] rowStartMs;
      int lastBar = Integer.MIN_VALUE;
      int lastX = -2;
      int lastRow = -1;
      int lastK = -1;
      volatile CustomUIPage page;
      volatile PageManager pm;
   }
}
