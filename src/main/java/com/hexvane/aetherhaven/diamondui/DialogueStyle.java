package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.ui.AetherhavenUiItemGrids;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.ToClientPacket;
import com.hypixel.hytale.protocol.packets.interface_.CustomHud;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.protocol.packets.interface_.SetPage;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.ItemGridSlot;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DialogueStyle {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String PAGE = "Aetherhaven/DialoguePage.ui";
   static final String ROW = "Aetherhaven/DialogueChoiceRow.ui";
   static final String ROW_ITEMS = "Aetherhaven/DialogueChoiceRowWithItems.ui";
   static final String ROOT = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot";
   static final String HDR = "#DialoguePanel #DialogueFill #HeaderRow";
   static final String HUD_ID = "AetherWalk_Dialogue";
   static final int HUD_Z = 100;
   private static final String TEXT_LIGHT = "#f0e6d2";
   private static final String TEXT_OFF = "#6d6658";
   private static final String STORY_TEXT = "#4a3626";
   private static final String STORY_OFF = "#b39c84";
   private static final String[] TAG_COLOURS = new String[]{"#7b4bb3", "#3f7fd0", "#4a9a57", "#d0782b", "#c4466c", "#2a9d8f", "#8c6a3a", "#5b6bd6"};
   private static final Pattern REP = Pattern.compile("(\\d{1,3})\\s*/\\s*100");
   private static final Pattern IDX = Pattern.compile("#ChoicesRoot\\[(\\d+)]");
   private static final int MAX = 32;
   static final String GIFT_LINE = "Oh, is that for me?";
   private static final int WINDOW = 6;
   static final String RC = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn";
   private static final String SCROLL = "AWScroll";
   private static final String SKIP = "AWSkip";
   private static final String HOVER = "AWHover";
   static final String ROW_GIFT_CIN = "Aetherhaven/DialogueChoiceRowGift_Cinematic.ui";
   private static final String ITEM_AMBER = "#9a6200";
   private static final Pattern BYE = Pattern.compile("(?:\\.|_)(?:goodbye|bye|leave)\"");
   private static final int FRAME_H = 189;
   private static final int ROW_H = 30;
   private static final int ROW_ITEMS_H = 54;
   private static final int LINE_H = 16;
   private static final int LINE_CHARS = 44;
   private static final String ITEM_GOLD = "#f6d66b";
   private static final String ITEM_INK = "#5b3d00";
   private static final Pattern HOVER_I = Pattern.compile("\"I\"\\s*:\\s*\"?(\\d+)");
   private static final String INK = "#1b1f29";
   private static final Map<UUID, Rows> ROWS = new ConcurrentHashMap<>();
   private static final Map<UUID, PageManager> PAGES = new ConcurrentHashMap<>();
   private static final Map<UUID, String> HELD = new ConcurrentHashMap<>();
   private static volatile Field ackField;
   private static volatile boolean ackBroken;
   static final double NAME_SIZE = (double)20.0F;
   static final int NAME_DY = 14;
   static final int TEXT_INDENT = 64;
   private static final String COL = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn";
   private static final Pattern ICON = Pattern.compile("UI/Custom/([A-Za-z0-9_\\-]+)\\.png");
   private static final Map<String, Boolean> BEIGE = new ConcurrentHashMap<>();
   private static final Pattern SLOT_ID = Pattern.compile("\"Id\"\\s*:\\s*\"([^\"]+)\"");
   private static int pickLogs;
   static final int RULE_OUT_LEFT = 30;
   static final int RULE_OUT_RIGHT = 40;
   private static int skipLogs;

   private DialogueStyle() {
   }

   static String style(UUID var0) {
      return Switches.diamond(var0) ? "cinematic" : "classic";
   }

   static String controls(UUID var0) {
      return "mouse";
   }

   static boolean wheel(UUID var0) {
      return false;
   }

   static int panelHeight(UUID var0) {
      String var1 = style(var0);
      return "cinematic".equals(var1) ? 280 : 255;
   }

   static void tick(UUID var0, PageManager var1) {
      if (var1 != null) {
         PAGES.put(var0, var1);
      }

   }

   static void held(UUID var0, String var1) {
      if (var1 == null) {
         HELD.remove(var0);
      } else {
         HELD.put(var0, var1);
      }

   }

   static String glyphName(UUID var0) {
      Rows var1 = (Rows)ROWS.get(var0);
      return var1 == null ? null : var1.glyphName;
   }

   static int nameLeft(UUID var0) {
      Rows var1 = (Rows)ROWS.get(var0);
      return var1 != null && var1.hasHeart ? 10 : 2;
   }

   static Rows rows(UUID var0) {
      return (Rows)ROWS.get(var0);
   }

   static PageManager pageManager(UUID var0) {
      return (PageManager)PAGES.get(var0);
   }

   static void forget(UUID var0) {
      Rows var1 = (Rows)ROWS.get(var0);
      if (var1 != null && var1.hud) {
         CamWatch.setControls(var0, "auto");
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] " + String.valueOf(var0) + " left during a wheel-controls conversation; switched them to mouse controls (/af wheel to turn it back on)");
      }

      ROWS.remove(var0);
      PAGES.remove(var0);
      HELD.remove(var0);
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      try {
         if (var1 instanceof SetPage var2) {
            Rows var30;
            if (var2.page == Page.None && (var30 = (Rows)ROWS.get(var0.getUuid())) != null) {
               var30.clientPage = false;
            }

            return false;
         } else {
            if (var1 instanceof CustomPage var3) {
               if (var3.commands != null) {
                  UUID var4 = var0.getUuid();
                  Rows var5 = (Rows)ROWS.computeIfAbsent(var4, (var0x) -> new Rows());
                  boolean var6 = var3.key != null && var3.key.endsWith(".DialoguePage");

                  for(CustomUICommand var10 : var3.commands) {
                     if (var10 != null && var10.type == CustomUICommandType.Append && "Aetherhaven/DialoguePage.ui".equals(trim(var10.text))) {
                        var6 = true;
                     }
                  }

                  if (!var6) {
                     if (var5.hud) {
                        hide(var0, var5);
                     }

                     var5.clientPage = true;
                     return false;
                  }

                  String var31;
                  var5.style = var31 = style(var4);
                  if ("classic".equals(var31)) {
                     if (var5.hud) {
                        hide(var0, var5);
                     }

                     return false;
                  }

                  boolean var32 = wheel(var4);
                  String var33 = "_Cinematic" + (var32 ? "Hud" : "") + ".ui";
                  boolean var34 = !var32;
                  boolean var11 = true;
                  boolean var12 = false;
                  BitSet var13 = new BitSet();
                  int var14 = -1;

                  for(CustomUICommand var18 : var3.commands) {
                     if (var18 != null && var18.type == CustomUICommandType.Set && var18.selector != null && var18.selector.endsWith("#Text.TextSpans") && var18.data != null && (var18.data.contains("gift.confirmYes") || var18.data.contains("dialogue.gift.offer"))) {
                        int var19 = index(var18.selector);
                        if (var19 >= 0) {
                           var13.set(var19);
                        }

                        if (var19 >= 0 && var18.data.contains("gift.confirmYes")) {
                           var14 = var19;
                        }
                     }
                  }

                  UICommandBuilder var35 = new UICommandBuilder();
                  ArrayList<CustomUICommand> var36 = new ArrayList<>(var3.commands.length + 8);
                  boolean var37 = false;

                  for(CustomUICommand var21 : var3.commands) {
                     if (var21 != null) {
                        String var22 = var21.selector;
                        if (var21.type == CustomUICommandType.Set && var22 != null && var21.data != null && var22.startsWith("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[") && var22.endsWith(" #Text.TextSpans")) {
                           int var23 = index(var22);
                           if (var23 >= 0 && var23 < 32) {
                              var5.bye.set(var23, BYE.matcher(var21.data).find());
                              if (var5.h[var23] > 0 && var5.h[var23] <= 30) {
                                 String var24 = DialogueWords.plain(var21.data, var0.getLanguage());
                                 if (var24 != null) {
                                    var5.h[var23] = 30 + 16 * (Math.max(1, (var24.length() + 44 - 1) / 44) - 1);
                                 }
                              }
                           }
                        }

                        if (var21.type == CustomUICommandType.Append) {
                           String var60 = trim(var21.text);
                           if ("Aetherhaven/DialoguePage.ui".equals(var60)) {
                              var21.text = "Aetherhaven/DialoguePage.ui".replace(".ui", var33);
                              resetRows(var5);
                              var37 = true;
                              var12 = true;
                           } else if ("Aetherhaven/DialogueChoiceRow.ui".equals(var60) || "Aetherhaven/DialogueChoiceRowWithItems.ui".equals(var60)) {
                              int var64 = var5.count;
                              boolean var65 = var13.get(var64) && "Aetherhaven/DialogueChoiceRow.ui".equals(var60) && HELD.get(var4) != null;
                              boolean var66 = var65 && var34 && icon((String)HELD.get(var4)) != null;
                              var21.text = var66 ? "Aetherhaven/DialogueChoiceRowGift_Cinematic.ui" : (var65 ? "Aetherhaven/DialogueChoiceRowWithItems.ui" : var60).replace(".ui", var33);
                              if (var64 < 32) {
                                 var5.disabled[var64] = false;
                                 var5.items[var64] = var65 || "Aetherhaven/DialogueChoiceRowWithItems.ui".equals(var60);
                                 var5.data[var64] = null;
                                 var5.h[var64] = var66 ? 54 : (var5.items[var64] ? 50 : 30);
                              }

                              ++var5.count;
                              var37 = true;
                              if (var65) {
                                 giftItem(var35, "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var64 + "]", (String)HELD.get(var4), var32, var66);
                              }
                           }
                        } else if (var21.type == CustomUICommandType.Clear && "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot".equals(var22)) {
                           resetRows(var5);
                           var37 = true;
                        } else {
                           if (var32 && var22 != null && var22.contains("#HeartSlots")) {
                              if (var21.type == CustomUICommandType.Set && var22.endsWith("#HeartSlots.TooltipText") && var21.data != null) {
                                 Matcher var59 = REP.matcher(var21.data);
                                 if (var59.find()) {
                                    friendship(var0, var5, Integer.parseInt(var59.group(1)), false);
                                    heart(var35, Integer.parseInt(var59.group(1)), false, false, var0.getUuid());
                                    var5.hasHeart = true;
                                 }
                              } else if (var21.type == CustomUICommandType.Set && var22.endsWith("#HeartSlots.Visible") && var21.data != null && var21.data.contains("false")) {
                                 var35.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame.Visible", false);
                                 indent(var35, false);
                                 var5.hasHeart = false;
                                 DialogueFx.sparkle(var0.getUuid(), (PageManager)null, false);
                              }
                              continue;
                           }

                           if (var32 && var22 != null && (var22.contains("#RequirementItems") || var22.contains("#ItemRequirementsPanel"))) {
                              int var58;
                              if (var21.type == CustomUICommandType.Set && var22.endsWith("#RequirementItems.Slots") && (var58 = index(var22)) >= 0) {
                                 itemIcons(var35, "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var58 + "]", var21.data);
                              }
                              continue;
                           }

                           if (var32 && var21.type == CustomUICommandType.Set && var22 != null && var22.endsWith(".TooltipText")) {
                              continue;
                           }

                           if (var21.type == CustomUICommandType.Set && var22 != null && var22.endsWith("#BodyText.TextSpans") && var21.data != null && var21.data.contains("gift.confirmBody")) {
                              UICommandBuilder var57 = new UICommandBuilder();
                              var57.set(var22, Message.raw("Oh, is that for me?"));
                              CustomUICommand[] var63 = var57.getCommands();
                              if (var63.length == 1 && var63[0].data != null) {
                                 var21.data = var63[0].data;
                              }
                           } else if (var21.type == CustomUICommandType.Set && var22 != null && var22.endsWith("#ChoiceIcon.AssetPath") && var21.data != null) {
                              var21.data = beigeIcon(var21.data);
                           } else if (var21.type == CustomUICommandType.Set && var22 != null) {
                              if (var22.startsWith("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[") && var22.endsWith(".Disabled")) {
                                 int var56 = index(var22);
                                 if (var56 >= 0 && var56 < 32) {
                                    var5.disabled[var56] = var21.data != null && var21.data.contains("true");
                                 }

                                 if (var32) {
                                    continue;
                                 }

                                 if (var34 && var56 >= 0) {
                                    var21.selector = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var56 + "] #RowBtn.Disabled";
                                 }
                              } else if (var34 && var22.startsWith("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[") && var22.endsWith(" #Text.TextSpans")) {
                                 String var10001 = var22.substring(0, var22.length() - " #Text.TextSpans".length());
                                 var21.selector = var10001 + " #RowBtn.TextSpans";
                              } else {
                                 if (var34 && var22.startsWith("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[") && var22.endsWith(" #Text.Style.TextColor")) {
                                    continue;
                                 }

                                 if (var22.endsWith("#HeartSlots.TooltipText") && var21.data != null) {
                                    Matcher var55 = REP.matcher(var21.data);
                                    if (var55.find()) {
                                       friendship(var0, var5, Integer.parseInt(var55.group(1)), false);
                                       heart(var35, Integer.parseInt(var55.group(1)), true, false, var0.getUuid());
                                       var5.hasHeart = true;
                                    }
                                 } else if (var22.endsWith("#HeartSlots.Visible") && var21.data != null && var21.data.contains("false")) {
                                    var35.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame.Visible", false);
                                    indent(var35, false);
                                    var5.hasHeart = false;
                                    DialogueFx.sparkle(var0.getUuid(), (PageManager)null, false);
                                 } else if (var22.endsWith("#Speaker.TextSpans") && var21.data != null) {
                                    var5.curSpeaker = var21.data;
                                    String var54 = DialogueWords.plain(var21.data, var0.getLanguage());
                                    DialogueWords.learnPerson(var54);
                                    String var62 = "#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameFrame";
                                    boolean var25 = NameFont.supports(var54);
                                    var5.glyphName = var25 ? var54 : null;
                                    var35.set(var62 + " #Speaker.Visible", !var25);
                                    var35.set(var62 + " #AWNameGlyphs.Visible", var25);
                                    if (var25) {
                                       TalkLife.Talk var26 = (TalkLife.Talk)TalkLife.BY_PLAYER.get(var0.getUuid());
                                       DialogueJob.Info var27 = var26 == null ? null : var26.job;
                                       boolean var28 = "cinematic".equals(var5.style);
                                       NameFont.show(var35, var62 + " #AWNameGlyphs", "AWN", var54, (double)20.0F, (double)0.0F, 56, var28 ? DialogueJob.nameDy(var27) : 14, (String)null);
                                       if (var27 != null && var28) {
                                          DialogueJob.show(var35, var27, var5.hasHeart, (String)null);
                                       }
                                    }
                                 }
                              }
                           }
                        }

                        var36.add(var21);
                     }
                  }

                  if (var37) {
                     TalkLife.lineShown(var4);
                  }

                  if (var3.eventBindings != null) {
                     UIEventBuilder var39 = new UIEventBuilder();

                     for(CustomUIEventBinding var53 : var3.eventBindings) {
                        if (var53 != null && var53.type == CustomUIEventBindingType.Activating && var53.selector != null && var53.selector.startsWith("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[")) {
                           int var61 = index(var53.selector);
                           if (var61 >= 0 && var61 < 32) {
                              var5.data[var61] = var53.data;
                           }

                           if (var61 >= 0 && var61 == var14) {
                              var5.giftYesData = var53.data;
                           }

                           if (var34 && var61 >= 0 && var53.selector.equals("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var61 + "]")) {
                              var53.selector = "#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var61 + "] #RowBtn";
                           }

                           if (var34 && var61 >= 0 && var61 < 32) {
                              var39.addEventBinding(CustomUIEventBindingType.MouseEntered, var53.selector, (new EventData()).append("Action", "AWHover").append("I", String.valueOf(var61)), false);
                           }
                        }
                     }

                     CustomUIEventBinding[] var44 = var39.getEvents();
                     if (var44.length > 0) {
                        CustomUIEventBinding[] var48 = (CustomUIEventBinding[])Arrays.copyOf(var3.eventBindings, var3.eventBindings.length + var44.length);
                        System.arraycopy(var44, 0, var48, var3.eventBindings.length, var44.length);
                        var3.eventBindings = var48;
                     }
                  }

                  if (!var32) {
                     if (var5.hud) {
                        hide(var0, var5);
                     }

                     if (var34 && var12) {
                        UIEventBuilder var41 = new UIEventBuilder();
                        var41.addEventBinding(CustomUIEventBindingType.Activating, "#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock #AWSkip", (new EventData()).append("Action", "AWSkip"), false);
                        CustomUIEventBinding[] var46 = var41.getEvents();
                        CustomUIEventBinding[] var50 = var3.eventBindings == null ? new CustomUIEventBinding[0] : var3.eventBindings;
                        CustomUIEventBinding[] var52 = (CustomUIEventBinding[])Arrays.copyOf(var50, var50.length + var46.length);
                        System.arraycopy(var46, 0, var52, var50.length, var46.length);
                        var3.eventBindings = var52;
                     }

                     if (var34 && var37) {
                        centre(var35, var5);
                     }

                     var3.commands = concat((CustomUICommand[])var36.toArray(new CustomUICommand[0]), var35.getCommands());
                     return false;
                  }

                  if (var37) {
                     var5.sel = firstEnabled(var5);
                     var5.top = 0;
                     highlight(var35, var5, -1, var5.sel, true);
                  }

                  CustomUICommand[] var40 = concat((CustomUICommand[])var36.toArray(new CustomUICommand[0]), var35.getCommands());
                  boolean var45 = var3.isInitial || var3.clear;
                  if (var3.isInitial && var5.clientPage) {
                     var5.swallowDismissUntil = System.currentTimeMillis() + 1500L;
                     var5.clientPage = false;
                     var0.getPacketHandler().write((ToClientPacket)(new SetPage(Page.None, false)));
                  }

                  var0.getPacketHandler().write((ToClientPacket)(new CustomHud("AetherWalk_Dialogue", 100, var45, var40)));
                  var5.hud = true;
                  PageManager var49 = (PageManager)PAGES.get(var4);
                  if (var49 != null) {
                     var49.clearLegacyCustomPageAcknowledgements();
                  }

                  return true;
               }
            }

            return false;
         }
      } catch (Throwable var29) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] dialogue look could not be applied to this screen: " + String.valueOf(var29));
         return false;
      }
   }

   private static void resetRows(Rows var0) {
      var0.count = 0;
      Arrays.fill(var0.disabled, false);
      Arrays.fill(var0.items, false);
      Arrays.fill(var0.data, (Object)null);
      var0.sel = -1;
      var0.top = 0;
      var0.bye.clear();
      Arrays.fill(var0.h, 0);
   }

   private static CustomUICommand[] concat(CustomUICommand[] var0, CustomUICommand[] var1) {
      if (var1.length == 0) {
         return var0;
      } else {
         CustomUICommand[] var2 = (CustomUICommand[])Arrays.copyOf(var0, var0.length + var1.length);
         System.arraycopy(var1, 0, var2, var0.length, var1.length);
         return var2;
      }
   }

   static void hide(PlayerRef var0, Rows var1) {
      var1.hud = false;

      try {
         var0.getPacketHandler().write((ToClientPacket)(new CustomHud("AetherWalk_Dialogue", 100, true, new CustomUICommand[0])));
      } catch (Throwable var3) {
         ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] could not remove the conversation overlay: " + String.valueOf(var3));
      }

   }

   private static boolean pickable(Rows var0, int var1) {
      return var1 >= 0 && var1 < Math.min(var0.count, 32) && !var0.disabled[var1] && var0.data[var1] != null;
   }

   private static int firstEnabled(Rows var0) {
      for(int var1 = 0; var1 < Math.min(var0.count, 32); ++var1) {
         if (pickable(var0, var1)) {
            return var1;
         }
      }

      return Math.min(var0.count, 32) > 0 ? 0 : -1;
   }

   static boolean move(PlayerRef var0, int var1) {
      Rows var2 = (Rows)ROWS.get(var0.getUuid());
      if (var2 != null && var2.hud) {
         if (var1 != 0 && var2.count != 0) {
            synchronized(var2) {
               int var4 = Math.min(var2.count, 32);
               int var5 = var2.sel;
               int var6 = var1 > 0 ? 1 : -1;

               for(int var7 = 0; var7 < Math.abs(var1); ++var7) {
                  int var8;
                  for(var8 = var5 + var6; var8 >= 0 && var8 < var4 && !pickable(var2, var8); var8 += var6) {
                  }

                  if (var8 < 0 || var8 >= var4) {
                     break;
                  }

                  var5 = var8;
               }

               if (var5 == var2.sel) {
                  return true;
               } else {
                  UICommandBuilder var11 = new UICommandBuilder();
                  int var12 = var2.sel;
                  var2.sel = var5;
                  highlight(var11, var2, var12, var5, false);
                  var0.getPacketHandler().write((ToClientPacket)(new CustomHud("AetherWalk_Dialogue", 100, false, var11.getCommands())));
                  DialogueSound.play(var0, "AetherWalk_Dialogue_Scroll");
                  return true;
               }
            }
         } else {
            return true;
         }
      } else {
         return false;
      }
   }

   static String picked(UUID var0) {
      Rows var1 = (Rows)ROWS.get(var0);
      if (var1 != null && var1.hud) {
         synchronized(var1) {
            return pickable(var1, var1.sel) ? var1.data[var1.sel] : null;
         }
      } else {
         return null;
      }
   }

   private static void highlight(UICommandBuilder var0, Rows var1, int var2, int var3, boolean var4) {
      int var5 = Math.min(var1.count, 32);
      if (var2 >= 0 && var2 < var5 && var2 != var3) {
         var0.setObject("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var2 + "].Background", clearBar());
         var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var2 + "] #AWArrowBox #AWArrow.Visible", false);
         var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var2 + "] #Text.Style.TextColor", var1.disabled[var2] ? "#6d6658" : "#f0e6d2");
         if (var1.items[var2]) {
            var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var2 + "] #ItemName.Style.TextColor", "#f6d66b");
         }
      }

      if (var3 >= 0 && var3 < var5) {
         var0.setObject("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var3 + "].Background", selBar());
         var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var3 + "] #AWArrowBox #AWArrow.Visible", true);
         var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var3 + "] #Text.Style.TextColor", "#1b1f29");
         if (var1.items[var3]) {
            var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var3 + "] #ItemName.Style.TextColor", "#5b3d00");
         }
      }

      int var6 = var1.top;
      if (var3 >= 0) {
         if (var3 < var1.top) {
            var1.top = var3;
         }

         while(var1.top < var3 && cost(var1, var1.top, var3) > 6) {
            ++var1.top;
         }
      }

      if (var4 || var1.top != var6) {
         window(var0, var1, true);
      }

   }

   private static void window(UICommandBuilder var0, Rows var1, boolean var2) {
      int var3 = Math.min(var1.count, 32);
      int var4 = 0;
      int var5 = -1;
      boolean var6 = false;

      for(int var7 = 0; var7 < var3; ++var7) {
         boolean var8 = false;
         if (var7 >= var1.top && !var6) {
            int var9 = var1.items[var7] ? 2 : 1;
            if (var4 + var9 > 6 && var4 != 0) {
               var6 = true;
            } else {
               var8 = true;
               var4 += var9;
               var5 = var7;
            }
         }

         var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot[" + var7 + "].Visible", var8);
      }

      if (var2) {
         var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #AWUp.Visible", var1.top > 0);
         var0.set("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #AWDown.Visible", var5 >= 0 && var5 < var3 - 1);
      }

   }

   private static CustomUICommand[] scrollBy(Rows var0, int var1) {
      synchronized(var0) {
         int var3 = Math.min(var0.count, 32);
         if (var3 == 0) {
            return null;
         } else {
            int var4;
            for(var4 = var3 - 1; var4 > 0 && cost(var0, var4 - 1, var3 - 1) <= 6; --var4) {
            }

            int var5 = Math.max(0, Math.min(var4, var0.top + var1));
            if (var5 == var0.top) {
               return null;
            } else {
               var0.top = var5;
               UICommandBuilder var6 = new UICommandBuilder();
               window(var6, var0, true);
               return var6.getCommands();
            }
         }
      }
   }

   private static int cost(Rows var0, int var1, int var2) {
      int var3 = 0;

      for(int var4 = var1; var4 <= var2; ++var4) {
         var3 += var0.items[var4] ? 2 : 1;
      }

      return var3;
   }

   private static PatchStyle selBar() {
      return new PatchStyle(Value.of("Aetherhaven/AetherWalk/BeigePlain.png"), Value.of(10));
   }

   private static PatchStyle clearBar() {
      return new PatchStyle(Value.of("Aetherhaven/AetherWalk/Clear.png"));
   }

   private static void centre(UICommandBuilder var0, Rows var1) {
      try {
         int var2 = 0;
         int var3 = Math.min(var1.count, 32);

         for(int var4 = 0; var4 < var3; ++var4) {
            var2 += var1.h[var4] > 0 ? var1.h[var4] : 30;
         }

         int var7 = var3 > 0 ? Math.max(0, (189 - var2) / 2) : 0;
         Anchor var5 = new Anchor();
         var5.setTop(Value.of(var7));
         var0.setObject("#DialoguePanel #DialogueFill #DialogueColumns #DialogueRightColumn #ChoicesFrame #ChoicesScroll #ChoicesRoot.Anchor", var5);
      } catch (Throwable var6) {
         ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] choice centring: " + String.valueOf(var6));
      }

   }

   private static void giftItem(UICommandBuilder var0, String var1, String var2, boolean var3, boolean var4) {
      try {
         if (var4) {
            String var12 = icon(var2);
            Item var14 = (Item)Item.getAssetMap().getAsset(var2);
            if (var12 != null) {
               var0.set(var1 + " #AWOver #AWSlot #AWItem0.AssetPath", var12);
            }

            var0.set(var1 + " #AWOver #ItemName.TextSpans", var14 != null ? var14.getTranslationMessage() : Message.raw(var2));
            var0.set(var1 + " #AWOver #ItemName.Visible", true);
            var0.set(var1 + " #AWOver #AWSlot.Visible", true);
            return;
         }

         if (var3) {
            String var11 = icon(var2);
            if (var11 != null) {
               var0.set(var1 + " #AWItems #AWItem0.AssetPath", var11);
               var0.set(var1 + " #AWItems #AWItem0.Visible", true);
            }

            Item var13;
            Message var15 = (var13 = (Item)Item.getAssetMap().getAsset(var2)) != null ? var13.getTranslationMessage() : Message.raw(var2);
            var0.set(var1 + " #ItemName.TextSpans", var15);
            var0.set(var1 + " #ItemName.Visible", true);
            return;
         }

         ItemGridSlot var5 = AetherhavenUiItemGrids.slotForKnownItem(var2, 1);
         if (var5 == null) {
            var5 = AetherhavenUiItemGrids.plainSlotForUi(var2);
         }

         if (var5 == null) {
            return;
         }

         Anchor var6 = new Anchor();
         var6.setWidth(Value.of(48));
         var6.setHeight(Value.of(48));
         var0.setObject(var1 + " #ItemRequirementsPanel.Anchor", var6);
         Anchor var7 = new Anchor();
         var7.setWidth(Value.of(48));
         var7.setHeight(Value.of(48));
         var0.setObject(var1 + " #ItemRequirementsPanel #RequirementItems.Anchor", var7);
         AetherhavenUiItemGrids.setSlots(var0, var1 + " #ItemRequirementsPanel #RequirementItems", new ItemGridSlot[]{var5});
         Item var8 = (Item)Item.getAssetMap().getAsset(var2);
         Message var9 = var8 != null ? var8.getTranslationMessage() : Message.raw(var2);
         var0.set(var1 + " #ItemName.TextSpans", var9);
         var0.set(var1 + " #ItemName.Visible", true);
      } catch (Throwable var10) {
         ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] gift preview: " + String.valueOf(var10));
      }

   }

   static String heartPath(int var0) {
      if ((var0 = Math.max(0, Math.min(100, var0))) == 0) {
         return "UI/Custom/Aetherhaven/AetherWalk/Heart_0_00.png";
      } else {
         int var1 = Math.min(4, (var0 - 1) / 25 + 1);
         int var2 = var0 - (var1 - 1) * 25;
         return String.format("UI/Custom/Aetherhaven/AetherWalk/Heart_%d_%02d.png", var1, var2 <= 12 ? 5 : 10);
      }
   }

   private static void indent(UICommandBuilder var0, boolean var1) {
      int var2 = var1 ? 64 : 0;
      Anchor var3 = new Anchor();
      var3.setLeft(Value.of(var2 - 30));
      var3.setRight(Value.of(-40));
      var3.setHeight(Value.of(14));
      var3.setBottom(Value.of(2));
      var0.setObject("#DialoguePanel #DialogueFill #NameRule.Anchor", var3);
      Anchor var4 = new Anchor();
      var4.setLeft(Value.of(var2));
      var0.setObject("#DialoguePanel #DialogueFill #DialogueColumns #DialogueLeftColumn #TextBlock.Anchor", var4);
      Anchor var5 = new Anchor();
      var5.setLeft(Value.of(var1 ? 70 : 6));
      var5.setRight(Value.of(0));
      var5.setTop(Value.of(46));
      var5.setHeight(Value.of(14));
      var0.setObject("#DialoguePanel #DialogueFill #AWJobLine.Anchor", var5);
   }

   static boolean heartShown(UUID var0) {
      Rows var1 = (Rows)ROWS.get(var0);
      return var1 != null && var1.hasHeart;
   }

   private static void heart(UICommandBuilder var0, int var1, boolean var2, boolean var3, UUID var4) {
      var0.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame.Visible", true);
      if (!var3) {
         indent(var0, true);
      }

      if (var3) {
         var0.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepHeart.AssetPath", heartPath(var1));
      } else {
         if (!DialogueFx.fillTo(var4, var1)) {
            DialogueFx.drawBadge(var0, (double)var1);
            DialogueFx.stillStars(var0, var1 >= 100);
         }

         DialogueFx.sparkle(var4, (PageManager)PAGES.get(var4), var1 >= 100);
      }

      if (!var3) {
         Anchor var5 = new Anchor();
         var5.setLeft(Value.of(10));
         var5.setHeight(Value.of(56));
         var0.setObject("#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameFrame.Anchor", var5);
      }

      if (var2) {
         var0.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame.TooltipText", "Friendship " + Math.max(0, Math.min(100, var1)) + "/100");
      }

   }

   static String questIcon(String var0) {
      if ("exclamation".equals(var0)) {
         return "quest_offer";
      } else {
         return "placeholder_icon_256".equals(var0) ? "quest_offer" : var0;
      }
   }

   /**
    * Whether the mod jar carries this icon. The page is always sent the logical name ("name.png"); the icons are
    * packaged only as their 2x density file, so this server-side check looks for that file as well.
    */
   private static boolean iconPackaged(String name) {
      String base = "/Common/UI/Custom/Aetherhaven/AetherWalk/Icons/" + name;
      return DialogueStyle.class.getResource(base + "@" + PACKAGED_ICON_DENSITY + "x.png") != null || DialogueStyle.class.getResource(base + ".png") != null;
   }

   private static final int PACKAGED_ICON_DENSITY = 2;

   private static String beigeIcon(String var0) {
      Matcher var1 = ICON.matcher(var0);
      if (!var1.find()) {
         return var0;
      } else {
         String var2 = questIcon(var1.group(1));
         boolean var3 = BEIGE.computeIfAbsent(var2, DialogueStyle::iconPackaged);
         return var3 ? var0.replace(var1.group(0), "UI/Custom/Aetherhaven/AetherWalk/Icons/" + var2 + ".png") : var0;
      }
   }

   private static void itemIcons(UICommandBuilder var0, String var1, String var2) {
      if (var2 != null) {
         Matcher var3 = SLOT_ID.matcher(var2);
         int var4 = 0;

         while(var3.find() && var4 < 4) {
            String var5 = icon(var3.group(1));
            if (var5 != null) {
               var0.set(var1 + " #AWItems #AWItem" + var4 + ".AssetPath", var5);
               var0.set(var1 + " #AWItems #AWItem" + var4 + ".Visible", true);
               ++var4;
            }
         }
      }

   }

   private static String icon(String var0) {
      try {
         Item var1 = (Item)Item.getAssetMap().getAsset(var0);
         String var2 = var1 == null ? null : var1.getIcon();
         return var2 != null && !var2.isBlank() ? var2 : null;
      } catch (Throwable var3) {
         return null;
      }
   }

   private static void friendship(PlayerRef var0, Rows var1, int var2, boolean var3) {
      long var4 = System.currentTimeMillis();
      int var6 = var1.lastRep;
      boolean var7 = var1.curSpeaker != null && var1.curSpeaker.equals(var1.lastSpeaker) && var4 - var1.lastRepAt < 30000L;
      var1.lastRep = var2;
      var1.lastSpeaker = var1.curSpeaker;
      var1.lastRepAt = var4;
      if (!var3 && var7 && var6 >= 0 && var6 != var2 && var4 - var1.popAt >= 4000L) {
         int var8 = var2 - var6;
         boolean var9 = var4 - var1.giftAt < 10000L;
         if (var9) {
            var1.giftAt = 0L;
         }

         DialogueFx.play(var0, (PageManager)PAGES.get(var0.getUuid()), var8, var9 ? DialogueFx.tierFor(var8) : null, var6);
      }

   }

   private static boolean dbgClick(PlayerRef var0, String var1) {
      try {
         if (DialogueAnim.dbgOn() && !var1.contains("AWHover") && !var1.contains("AWScroll")) {
            String var10001 = var1.length() > 70 ? var1.substring(0, 70) : var1;
            DialogueAnim.dbg(var0, "click " + var10001 + " | " + DialogueAnim.describe(var0.getUuid()));
         }
      } catch (Throwable var3) {
      }

      return false;
   }

   static void noteClick(PlayerRef var0, String var1) {
      UUID var2 = var0.getUuid();
      Rows var3 = (Rows)ROWS.get(var2);
      if (var3 != null && var1 != null) {
         String var4 = squash(var1);
         boolean var5 = false;

         for(int var6 = 0; var6 < Math.min(var3.count, 32); ++var6) {
            if (var3.data[var6] != null && squash(var3.data[var6]).equals(var4)) {
               var5 = true;
               break;
            }
         }

         if (!var5 && !var4.contains("AWSkip") && !var4.contains("AWScroll") && !var4.contains("AWHover") && var3.count > 0) {
            var5 = true;
         }

         if (var5) {
            DialogueSound.play(var0, "AetherWalk_Dialogue_Pick");
         }

         if (pickLogs < 20) {
            ++pickLogs;
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] choice clicked: pick sound " + (var5 ? "played" : "not played (not a choice)") + " data=" + var4);
         }

         for(int var7 = 0; var7 < Math.min(var3.count, 32); ++var7) {
            if (var3.bye.get(var7) && var3.data[var7] != null && squash(var3.data[var7]).equals(var4)) {
               DialogueFarewell.say(var0, (PageManager)PAGES.get(var2));
               break;
            }
         }

         if (var3.giftYesData != null && squash(var1).equals(squash(var3.giftYesData))) {
            var3.giftAt = System.currentTimeMillis();
            var3.bannerItem = (String)HELD.get(var2);
            var3.bannerAt = var3.giftAt;
         }
      }

   }

   private static String squash(String var0) {
      return var0.replaceAll("\\s+", "");
   }

   private static int index(String var0) {
      Matcher var1 = IDX.matcher(var0);
      return var1.find() ? Integer.parseInt(var1.group(1)) : -1;
   }

   private static String trim(String var0) {
      return var0 == null ? null : var0.trim();
   }

   static boolean onInbound(PlayerRef var0, Packet var1) {
      try {
         if (DialogueAnim.dbgOn() && var1 instanceof CustomPageEvent var2) {
            if (var2.type == CustomPageEventType.Dismiss && DialogueAnim.has(var0.getUuid())) {
               DialogueAnim.dbg(var0, "the CLIENT closed the page (Dismiss) | " + DialogueAnim.describe(var0.getUuid()));
            }
         }

         return onInbound0(var0, var1);
      } catch (Throwable var3) {
         DialogueAnim.dbg(var0, "ERROR in the click filter: " + String.valueOf(var3));
         return false;
      }
   }

   private static boolean onInbound0(PlayerRef var0, Packet var1) {
      if (!(var1 instanceof CustomPageEvent var2)) {
         return false;
      } else {
         Rows var3 = (Rows)ROWS.get(var0.getUuid());
         if (var3 == null) {
            return false;
         } else if (var2.type == CustomPageEventType.Dismiss) {
            if (var3.hud && System.currentTimeMillis() < var3.swallowDismissUntil) {
               return true;
            } else {
               var3.clientPage = false;
               return false;
            }
         } else if (var2.type == CustomPageEventType.Data && var2.data != null) {
            if (dbgClick(var0, var2.data)) {
               return false;
            } else if (var2.data.contains("AWHover")) {
               Matcher var15 = HOVER_I.matcher(var2.data);
               int var17 = var15.find() ? Integer.parseInt(var15.group(1)) : -1;
               long var19 = System.currentTimeMillis();
               boolean var8 = DialogueGate.choicesShown(var0.getUuid());
               synchronized(var3) {
                  boolean var10 = var8 && pickable(var3, var17);
                  if (var10 && (var17 != var3.hoverRow || var19 - var3.hoverAt > 250L)) {
                     DialogueSound.play(var0, "AetherWalk_Dialogue_Hover");
                     var3.hoverRow = var17;
                     var3.hoverAt = var19;
                  }

                  return true;
               }
            } else if (var2.data.contains("AWSkip")) {
               boolean var14 = DialogueAnim.skip(var0.getUuid());
               if (skipLogs < 12) {
                  ++skipLogs;
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] click on the text arrived (skip %s)", var14 ? "taken" : "nothing to skip");
               }

               return true;
            } else if (!var2.data.contains("AWScroll") && DialogueAnim.catchClick(var0, var0.getUuid())) {
               return true;
            } else {
               noteClick(var0, var2.data);
               DialogueFx.quiet(var0.getUuid(), 900L);
               if (var2.data.contains("AWScroll")) {
                  PageManager var13 = (PageManager)PAGES.get(var0.getUuid());
                  var var16 = var0.getReference();
                  if (var13 != null && var16 != null && var16.isValid()) {
                     int var18 = var2.data.contains("\"-1\"") ? -1 : 1;
                     World var7 = ((EntityStore)var16.getStore().getExternalData()).getWorld();
                     var7.execute(() -> {
                        CustomUIPage var3x = var13.getCustomPage();
                        if (isDialogue(var3x)) {
                           CustomUICommand[] var4 = scrollBy(var3, var18);
                           if (var4 != null) {
                              var13.updateLegacyCustomPage(new CustomPage(var3x.getClass().getName(), false, false, var3x.getLifetime(), var4, UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
                           }
                        }

                     });
                  }

                  return true;
               } else {
                  PageManager var4 = (PageManager)PAGES.get(var0.getUuid());
                  if (var4 != null && isDialogue(var4.getCustomPage()) && pendingAcks(var4) > 0) {
                     var var5 = var0.getReference();
                     if (var5 != null && var5.isValid()) {
                        World var6 = ((EntityStore)var5.getStore().getExternalData()).getWorld();
                        retry(var6, var5, var4, var2, System.currentTimeMillis() + 800L);
                        return true;
                     } else {
                        return false;
                     }
                  } else {
                     return false;
                  }
               }
            }
         } else {
            return false;
         }
      }
   }

   private static void retry(World var0, Ref<EntityStore> var1, PageManager var2, CustomPageEvent var3, long var4) {
      HytaleServer.get().getTaskScheduler().schedule(() -> var0.execute(() -> {
            if (var1.isValid()) {
               if (pendingAcks(var2) > 0 && System.currentTimeMillis() < var4) {
                  retry(var0, var1, var2, var3, var4);
               } else {
                  var var6 = var1.getStore();
                  var2.handleLegacyCustomPageEvent(var1, var6, var3);
               }
            }

         }), 15L, TimeUnit.MILLISECONDS);
   }

   static boolean isDialogue(CustomUIPage var0) {
      return var0 != null && var0.getClass().getName().endsWith(".DialoguePage");
   }

   private static int pendingAcks(PageManager var0) {
      if (ackBroken) {
         return 0;
      } else {
         try {
            Field var1 = ackField;
            if (var1 == null) {
               var1 = PageManager.class.getDeclaredField("customPageRequiredAcknowledgments");
               var1.setAccessible(true);
               ackField = var1;
            }

            int var2;
            Object var3;
            if ((var3 = var1.get(var0)) instanceof AtomicInteger) {
               AtomicInteger var4 = (AtomicInteger)var3;
               var2 = var4.get();
            } else {
               var2 = 0;
            }

            return var2;
         } catch (Throwable var5) {
            ackBroken = true;
            return 0;
         }
      }
   }

   static final class Rows {
      int count;
      final boolean[] disabled = new boolean[32];
      volatile String glyphName;
      volatile boolean hasHeart;
      int hoverRow = -1;
      long hoverAt;
      final BitSet bye = new BitSet();
      final int[] h = new int[32];
      final boolean[] items = new boolean[32];
      final String[] data = new String[32];
      volatile String style = "classic";
      volatile boolean hud;
      volatile boolean clientPage;
      volatile long swallowDismissUntil;
      int sel = -1;
      int top;
      volatile int lastRep = -1;
      volatile String lastSpeaker;
      volatile String curSpeaker;
      volatile long lastRepAt;
      volatile String giftYesData;
      volatile long giftAt;
      volatile String bannerItem;
      volatile long popAt;
      volatile long bannerAt;
   }
}
