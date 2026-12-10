package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class DialogueFx {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String HDR = "#DialoguePanel #DialogueFill #HeaderRow";
   private static final String POP = "#AWPopLayer #AWPopCol #AWPop";
   private static final String T = "UI/Custom/Aetherhaven/AetherWalk/";
   static final int BADGE = 56;
   static final int BADGE_BIG = 64;
   static final long FLOAT_MS = 1950L;
   private static final long FILL = 450L;
   private static final long FILL_A = 300L;
   private static final long FLASH = 360L;
   private static final long FILL_B = 260L;
   private static final long BOUNCE_AT = 170L;
   private static final long BOUNCE_LEN = 180L;
   private static final Map<UUID, P> FX = new ConcurrentHashMap<>();
   private static final Map<UUID, Card> MEET = new ConcurrentHashMap<>();
   private static final Map<UUID, Card> GIFT = new ConcurrentHashMap<>();
   private static final long CARD_IN = 480L;
   private static final long MEET_HOLD = 2600L;
   private static final long GIFT_HOLD = 2800L;
   private static final long CARD_OUT = 480L;
   private static final long TAG_IN = 600L;
   private static final int LEVELS = 8;
   private static final int NAME_SLIDE = 26;
   private static final String MEET_SEL = "#AWMeet";
   private static final String GIFT_SEL = "#AWGiftLayer #AWGiftCol #AWGift";
   private static ScheduledFuture<?> driver;
   private static final String TAG = "#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameWrap";
   private static final String RULE = "#DialoguePanel #DialogueFill #NameRule #NameRuleCol";
   private static final String[] TAG_NAME = new String[]{"#05070a", "#4b4639", "#8a816c", "#c4b797", "#f3e5c5"};
   private static final Map<UUID, RepSeen> REPS = new ConcurrentHashMap<>();
   private static final int[][] STAR_SPOTS = new int[][]{{45, 10, 12}, {10, 46, 9}, {11, 11, 8}, {46, 45, 10}, {39, 23, 6}, {17, 34, 6}};
   private static final int[][] STARS = new int[][]{{0, 3, 0}, {1, 4, 400}, {2, 5, 800}};
   private static final long STAR_PERIOD = 1200L;
   private static final long STAR_ON = 750L;
   private static final long STAR_STEP = 100L;
   private static final Map<UUID, Sparkle> SPARKLES = new ConcurrentHashMap<>();
   static final int PT_MAX = 10;
   static final int PT_SIZE = 12;
   static final int PT_R = 44;
   static final int PT_CENTRE = 28;
   static final long PT_APPEAR = 667L;
   static final long PT_ZOOM = 300L;
   static final long PT_HOLD = 250L;
   static final long PT_STAG = 180L;
   static final long PT_POP = 420L;
   static final long PT_EASE = 140L;
   static final long PT_BUMP = 90L;
   static final long PT_BREATH = 2140L;
   static final String[] TIER_COLOURS = new String[]{"#7c54d2", "#4ab264", "#4692ec", "#e84a60"};
   private static final Map<UUID, Long> WAIT = new ConcurrentHashMap<>();
   private static volatile Field ackField;
   static final long ACK_WAIT_MS = 250L;
   private static boolean pumpWarned;
   private static final String GLYPH_FROM = "#262523";
   private static final String NAME_FROM = "#24211b";
   private static final String NAME_TO = "#f3e5c5";
   private static final String JOB_FROM = "#1f1d18";
   private static final String JOB_TO = "#beb08c";
   static final int MEET_BOTTOM = 290;
   static final int GIFT_W = 360;

   private DialogueFx() {
   }

   static synchronized void start() {
      if (driver == null) {
         driver = HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(DialogueFx::pump, 500L, 33L, TimeUnit.MILLISECONDS);
      }

   }

   static synchronized void stop() {
      if (driver != null) {
         driver.cancel(false);
      }

      driver = null;
      FX.clear();
   }

   static void forget(UUID var0) {
      FX.remove(var0);
      SPARKLES.remove(var0);
      MEET.remove(var0);
      GIFT.remove(var0);
   }

   static boolean meetCardActive(UUID var0) {
      Card var1 = var0 == null ? null : (Card)MEET.get(var0);
      return var1 != null && !var1.done;
   }

   static void meet(PlayerRef var0, PageManager var1, String var2, String var3) {
      if (var0 != null && var1 != null && var2 != null) {
         Card var4 = new Card();
         var4.pr = var0;
         var4.pm = var1;
         var4.meet = true;
         var4.name = var2;
         var4.job = var3;
         var4.start = System.currentTimeMillis() + 350L;
         MEET.put(var0.getUuid(), var4);
      }
   }

   private static void send(PageManager var0, UICommandBuilder var1) {
      CustomUIPage var2 = var0 == null ? null : var0.getCustomPage();
      if (DialogueStyle.isDialogue(var2)) {
         var0.updateLegacyCustomPage(new CustomPage(var2.getClass().getName(), false, false, var2.getLifetime(), var1.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
      }
   }

   static void hideTag(PlayerRef var0, PageManager var1) {
      if (var1 != null) {
         UICommandBuilder var2 = new UICommandBuilder();
         var2.set("#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameWrap.Visible", false);
         var2.set("#DialoguePanel #DialogueFill #NameRule #NameRuleCol.Visible", false);
         if (var0 != null && DialogueJob.has(var0.getUuid())) {
            DialogueJob.hide(var2);
         }

         try {
            send(var1, var2);
         } catch (Throwable var4) {
            ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] hide name tag: " + String.valueOf(var4));
         }

      }
   }

   static void showTag(PlayerRef var0, PageManager var1) {
      if (var1 != null) {
         UICommandBuilder var2 = new UICommandBuilder();
         tagStep(var2, (double)1.0F, (double)1.0F, var0 == null ? 2 : DialogueStyle.nameLeft(var0.getUuid()), var0 == null ? null : DialogueStyle.glyphName(var0.getUuid()));
         if (var0 != null) {
            DialogueJob.restore(var2, var0.getUuid());
         }

         try {
            send(var1, var2);
         } catch (Throwable var4) {
            ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] show name tag: " + String.valueOf(var4));
         }

      }
   }

   private static void tagStep(UICommandBuilder var0, double var1, double var3, int var5, String var6) {
      int var7 = tex(var1);
      var0.set("#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameWrap.Visible", true);
      var0.set("#DialoguePanel #DialogueFill #NameRule #NameRuleCol.Visible", true);
      var0.set("#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameWrap #SpeakerNameFrame #Speaker.Style.TextColor", mix(TAG_NAME[0], TAG_NAME[4], var1));
      if (var6 != null) {
         NameFont.tint(var0, "#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameWrap #SpeakerNameFrame #AWNameGlyphs", "AWN", var6, var1 >= (double)1.0F ? "#ffffff" : mix("#050505", "#ffffff", var1));
      }

      Anchor var8 = new Anchor();
      var8.setLeft(Value.of(var5 - (int)Math.round((double)26.0F * ((double)1.0F - var3))));
      var8.setHeight(Value.of(56));
      var0.setObject("#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameWrap #SpeakerNameFrame.Anchor", var8);
      boolean var9 = var7 >= 7;
      var0.setObject("#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameWrap #RepHeartFrame.Background", var9 ? new PatchStyle(Value.of("Aetherhaven/AetherWalk/Clear.png")) : (new PatchStyle(Value.of("Aetherhaven/AetherWalk/NameDiamond.png"))).setColor(Value.of(mix("#050505", "#ffffff", var1))));
      var0.set("#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameWrap #RepHeartFrame #RepHeart.Visible", var9);
      var0.set("#DialoguePanel #DialogueFill #HeaderRow #SpeakerNameWrap #RepHeartFrame #RepLine.Visible", var9);
      var0.setObject("#DialoguePanel #DialogueFill #NameRule #NameRuleCol #NameRuleL.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/RuleL_a" + var7 + ".png")));
      var0.setObject("#DialoguePanel #DialogueFill #NameRule #NameRuleCol #NameRuleD.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/RuleDia_a" + var7 + ".png")));
      var0.setObject("#DialoguePanel #DialogueFill #NameRule #NameRuleCol #NameRuleR.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/RuleR_a" + var7 + ".png")));
   }

   static double ease(double var0) {
      var0 = Math.max((double)0.0F, Math.min((double)1.0F, var0));
      return var0 * var0 * ((double)3.0F - (double)2.0F * var0);
   }

   static int tex(double var0) {
      return Math.max(1, Math.min(8, (int)Math.round(var0 * (double)8.0F)));
   }

   static String mix(String var0, String var1, double var2) {
      var2 = Math.max((double)0.0F, Math.min((double)1.0F, var2));
      int var4 = Integer.parseInt(var0.substring(1), 16);
      int var5 = Integer.parseInt(var1.substring(1), 16);
      int var6 = (int)Math.round((double)(var4 >> 16 & 255) + (double)((var5 >> 16 & 255) - (var4 >> 16 & 255)) * var2);
      int var7 = (int)Math.round((double)(var4 >> 8 & 255) + (double)((var5 >> 8 & 255) - (var4 >> 8 & 255)) * var2);
      int var8 = (int)Math.round((double)(var4 & 255) + (double)((var5 & 255) - (var4 & 255)) * var2);
      return String.format("#%02x%02x%02x", var6, var7, var8);
   }

   static void banner(PlayerRef var0, PageManager var1, String var2) {
      banner(var0, var1, var2, (String)null, 0, "You gave");
   }

   static void banner(PlayerRef var0, PageManager var1, String var2, String var3, int var4, String var5) {
      if (var0 != null && var1 != null && (var2 != null || var3 != null)) {
         Card var6 = new Card();
         var6.pr = var0;
         var6.pm = var1;
         var6.item = var2;
         var6.name = var3;
         var6.job = var5;
         var6.count = var4;
         var6.start = System.currentTimeMillis() + 150L;
         GIFT.put(var0.getUuid(), var6);
      }
   }

   static void play(PlayerRef var0, PageManager var1, int var2, Gift var3, int var4) {
      if (var1 != null && var0 != null && AetherhavenWalkPlugin.config().dialogueHeartPop) {
         if (var2 > 0 || var3 != null) {
            var4 = resolveFrom(var0.getUuid(), var2, var4, System.currentTimeMillis());
            if (!TalkLife.titleCardShowing(var0.getUuid())) {
               P var5 = new P();
               var5.pr = var0;
               var5.pm = var1;
               var5.delta = var2;
               var5.gift = var3;
               var5.start = System.currentTimeMillis() + 100L;
               if (var2 > 0 && var4 >= 0 && var4 < 100) {
                  var5.from = var4;
                  var5.to = Math.min(100, var4 + var2);
                  var5.n = Math.min(var2, 10);
               }

               FX.put(var0.getUuid(), var5);
               if (var3 != null) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] gift heart effect: reaction " + String.valueOf(var3) + ", +" + var2 + ", friendship was " + var4 + (var5.n > 0 ? " (diamonds)" : " (old pop: the starting friendship is unknown or full)"));
               }

               if (var5.n <= 0 && var2 > 0) {
                  HytaleServer.get().getTaskScheduler().schedule(() -> DialogueSound.play(var0, "AetherWalk_HeartGain"), 90L, TimeUnit.MILLISECONDS);
               }

            }
         }
      }
   }

   private static void noteRep(UUID var0, int var1) {
      if (var0 != null) {
         RepSeen var2 = (RepSeen)REPS.computeIfAbsent(var0, (var0x) -> new RepSeen());
         if (var2.rep != var1) {
            var2.prev = var2.rep;
            var2.rep = var1;
            var2.at = System.currentTimeMillis();
         }

      }
   }

   static int resolveFrom(UUID var0, int var1, int var2, long var3) {
      RepSeen var5 = var0 == null ? null : (RepSeen)REPS.get(var0);
      if (var5 != null && var1 > 0) {
         int var6 = var2 < 0 ? var5.rep : var2;
         if (var6 >= 0 && var6 == var5.rep && var5.prev >= 0 && var5.rep - var5.prev == var1 && var3 - var5.at < 3000L) {
            var6 = var5.prev;
         }

         return var6;
      } else {
         return var2;
      }
   }

   static boolean fillTo(UUID var0, int var1) {
      noteRep(var0, var1);
      P var2 = var0 == null ? null : (P)FX.get(var0);
      if (var2 != null && var2.from >= 0 && !var2.filled && !var2.done) {
         if (var1 >= var2.from) {
            var2.to = Math.min(100, var1);
         }

         return true;
      } else {
         return false;
      }
   }

   static void sparkle(UUID var0, PageManager var1, boolean var2) {
      if (var0 != null) {
         if (var2 && var1 != null && AetherhavenWalkPlugin.config().dialogueSparkle) {
            Sparkle var3 = (Sparkle)SPARKLES.computeIfAbsent(var0, (var0x) -> new Sparkle());
            var3.pm = var1;
         } else {
            SPARKLES.remove(var0);
         }
      }
   }

   static void quiet(UUID var0, long var1) {
      Sparkle var3 = (Sparkle)SPARKLES.get(var0);
      if (var3 != null) {
         var3.quietUntil = System.currentTimeMillis() + var1;
      }

   }

   static int[][] starsAt(long var0) {
      long var2 = var0 / 100L * 100L;
      int[][] var4 = new int[STARS.length][];

      for(int var5 = 0; var5 < STARS.length; ++var5) {
         long var6 = Math.floorMod(var2 - (long)STARS[var5][2], 2400L);
         int[] var8 = STAR_SPOTS[var6 < 1200L ? STARS[var5][0] : STARS[var5][1]];
         double var9 = (double)(var6 % 1200L) / (double)750.0F;
         if (var9 < (double)1.0F) {
            int var11 = (int)Math.round((double)var8[2] * Math.pow(Math.sin(Math.PI * var9), (double)1.5F));
            if (var11 >= 2) {
               var4[var5] = new int[]{var8[0], var8[1], var11};
            }
         }
      }

      return var4;
   }

   private static void star(UICommandBuilder var0, int var1, int[] var2) {
      String var3 = "#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepStar" + var1;
      var0.set(var3 + ".Visible", var2 != null);
      if (var2 != null) {
         var0.setObject(var3 + ".Anchor", anchor(var2[0] - var2[2] / 2, var2[1] - var2[2] / 2, var2[2], var2[2]));
      }

   }

   static void stillStars(UICommandBuilder var0, boolean var1) {
      star(var0, 0, var1 ? new int[]{STAR_SPOTS[0][0], STAR_SPOTS[0][1], 10} : null);
      star(var0, 1, var1 ? new int[]{STAR_SPOTS[1][0], STAR_SPOTS[1][1], 8} : null);
      star(var0, 2, (int[])null);
   }

   private static void twinkle(UUID var0, Sparkle var1) {
      CustomUIPage var2 = var1.pm.getCustomPage();
      if (!DialogueStyle.isDialogue(var2)) {
         SPARKLES.remove(var0, var1);
      } else {
         long var3 = System.currentTimeMillis();
         if (var3 >= var1.quietUntil) {
            if (!holdForAck(var0, var1.pm)) {
               P var5 = (P)FX.get(var0);
               if (var5 == null || var5.from < 0 || var5.filled) {
                  int[][] var6 = starsAt(var3);
                  StringBuilder var7 = new StringBuilder();

                  for(int[] var11 : var6) {
                     var7.append(var11 == null ? "-" : var11[0] + "," + var11[1] + "," + var11[2]).append(';');
                  }

                  if (!var7.toString().equals(var1.lastKey)) {
                     var1.lastKey = var7.toString();
                     UICommandBuilder var12 = new UICommandBuilder();

                     for(int var13 = 0; var13 < var6.length; ++var13) {
                        star(var12, var13, var6[var13]);
                     }

                     var1.pm.updateLegacyCustomPage(new CustomPage(var2.getClass().getName(), false, false, var2.getLifetime(), var12.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
                  }
               }
            }
         }
      }
   }

   static int crossing(int var0, int var1) {
      for(int var2 = 25; var2 <= 100; var2 += 25) {
         if (var0 < var2 && (var2 < var1 || var2 == 100 && var1 == 100)) {
            return var2;
         }
      }

      return -1;
   }

   static long fillLength(int var0, int var1) {
      int var2 = crossing(var0, var1);
      return var2 < 0 ? 450L : 660L + (var2 == 100 ? 0L : 260L);
   }

   static FillFrame fillAt(int var0, int var1, long var2) {
      FillFrame var4 = new FillFrame();
      int var5 = crossing(var0, var1);
      if (var2 < 0L) {
         var4.v = (double)var0;
      } else if (var5 < 0) {
         var4.spark = var2 < 450L;
         var4.v = var2 >= 450L ? (double)var1 : (double)var0 + (double)(var1 - var0) * ease3((double)var2 / (double)450.0F);
      } else if (var2 < 300L) {
         var4.spark = true;
         var4.v = (double)var0 + (double)(var5 - var0) * ease3((double)var2 / (double)300.0F);
      } else if (var2 < 660L) {
         long var6 = var2 - 300L;
         var4.v = var5 == 100 ? (double)100.0F : (double)var5 + 0.001;
         var4.gem = var5 / 25 - 1;
         var4.level = 4 - (int)Math.min(3L, var6 * 4L / 360L);
      } else {
         long var8 = var2 - 300L - 360L;
         var4.spark = var5 < 100 && var8 < 260L;
         var4.v = var5 != 100 && var8 < 260L ? (double)var5 + (double)(var1 - var5) * ease3((double)var8 / (double)260.0F) : (double)var1;
      }

      return var4;
   }

   static Plan plan(int var0, int var1, int var2) {
      Plan var3 = new Plan();
      var3.from = var0;
      var3.to = Math.max(var0, var1);
      var3.n = Math.max(1, Math.min(Math.min(var2, 10), Math.max(1, var3.to - var0)));
      var2 = var3.n;
      var3.pv = new int[var2];
      var3.cross = new int[var2];
      var3.land = new long[var2];
      var3.pitch = new int[var2];
      int var4 = 0;
      var3.spawn = new long[var2];
      var3.rx = new int[var2];
      var3.ry = new int[var2];
      long var5 = 1217L;
      double var7 = var2 > 1 ? Math.min((double)22.0F, (double)150.0F / (double)(var2 - 1)) : (double)0.0F;

      for(int var9 = 0; var9 < var2; ++var9) {
         var3.pv[var9] = var0 + (int)Math.round((double)((var9 + 1) * (var3.to - var0)) / (double)var2);
         int var10 = var9 == 0 ? var0 : var3.pv[var9 - 1];
         int var11 = var3.pv[var9];
         var3.cross[var9] = -1;
         int var12 = 25;

         label61: {
            while(true) {
               if (var12 > 100) {
                  break label61;
               }

               if (var12 < 100) {
                  if (var10 <= var12 && var12 < var11) {
                     break;
                  }
               } else if (var10 < 100 && var11 == 100) {
                  break;
               }

               var12 += 25;
            }

            var3.cross[var9] = var12;
         }

         long var17 = var5 + (long)var9 * 180L;
         var3.land[var9] = var9 == 0 ? var17 : Math.max(var17, var3.land[var9 - 1] + (var3.cross[var9 - 1] > 0 ? 2140L : 180L));
         var3.pitch[var9] = var4;
         var4 = var3.cross[var9] > 0 ? 0 : var4 + 1;
         var3.spawn[var9] = 667L;
         double var14 = Math.toRadians(((double)var9 - (double)(var2 - 1) / (double)2.0F) * var7);
         var3.rx[var9] = (int)Math.round((double)28.0F + (double)44.0F * Math.sin(var14));
         var3.ry[var9] = (int)Math.round((double)28.0F - (double)44.0F * Math.cos(var14));
      }

      var3.end = Math.max(var3.land[var2 - 1] + 420L, var3.land[var2 - 1] + 140L + (var3.cross[var2 - 1] > 0 ? 360L : 0L));
      return var3;
   }

   static FillFrame fillAt(Plan var0, long var1) {
      FillFrame var3 = new FillFrame();
      var3.v = (double)var0.from;

      for(int var4 = 0; var4 < var0.n && var1 >= var0.land[var4]; ++var4) {
         long var5 = var1 - var0.land[var4];
         int var7 = var4 == 0 ? var0.from : var0.pv[var4 - 1];
         int var8 = var0.pv[var4];
         int var9 = var0.cross[var4];
         if (var9 > 0 && var5 >= 140L && var5 < 500L) {
            var3.v = var9 == 100 ? (double)100.0F : (double)var9 + 0.001;
            var3.gem = var9 / 25 - 1;
            var3.level = 4 - (int)Math.min(3L, (var5 - 140L) * 4L / 360L);
            var3.spark = false;
         } else if (var5 < 140L) {
            int var10 = var9 > 0 ? var9 : var8;
            var3.v = (double)var7 + (double)(var10 - var7) * ease3((double)var5 / (double)140.0F);
            var3.spark = true;
         } else {
            var3.v = (double)var8;
            var3.spark = false;
         }
      }

      return var3;
   }

   static boolean bump(Plan var0, long var1) {
      for(int var3 = 0; var3 < var0.n; ++var3) {
         long var4 = var3 == var0.n - 1 ? 130L : 90L;
         if (var1 >= var0.land[var3] && var1 < var0.land[var3] + var4) {
            return true;
         }
      }

      return false;
   }

   static int[] gemAt(Plan var0, int var1, long var2) {
      if (var2 >= var0.spawn[var1] && var2 < var0.land[var1] + 420L) {
         if (var2 < var0.spawn[var1] + 300L) {
            double var7 = (double)(var2 - var0.spawn[var1]) / (double)300.0F;
            int var8 = (int)Math.round((double)12.0F * ease3(var7) * ((double)1.0F + (double)0.25F * Math.sin(Math.PI * var7)));
            return var8 >= 2 ? new int[]{var0.rx[var1], var0.ry[var1], var8} : null;
         } else if (var2 < var0.land[var1]) {
            return new int[]{var0.rx[var1], var0.ry[var1], 12};
         } else {
            double var4 = (double)(var2 - var0.land[var1]) / (double)420.0F;
            int var6 = (int)Math.round((double)12.0F * ((double)1.0F + (double)0.75F * Math.sin(Math.PI * Math.pow(var4, 0.55))) * ((double)1.0F - var4 * var4 * var4));
            return var6 >= 2 ? new int[]{var0.rx[var1], var0.ry[var1], var6} : null;
         }
      } else {
         return null;
      }
   }

   static int tierOf(double var0) {
      return var0 <= (double)0.0F ? 0 : Math.min(4, (int)Math.floor((var0 - 1.0E-9) / (double)25.0F) + 1);
   }

   static int lineStep(double var0) {
      int var2 = tierOf(var0);
      if (var2 == 0) {
         return 0;
      } else {
         return var0 >= (double)100.0F ? 25 : (int)Math.max(0L, Math.min(25L, Math.round(var0 - (double)((var2 - 1) * 25))));
      }
   }

   static void drawBadge(UICommandBuilder var0, double var1) {
      drawBadgeStep(var0, var1, false);
   }

   static int drawBadgeStep(UICommandBuilder var0, double var1, boolean var3) {
      var1 = Math.max((double)0.0F, Math.min((double)100.0F, var1));
      int var4 = tierOf(var1);
      String var10002 = var1 >= (double)100.0F ? "Badge_BMax" : "Badge_B" + var4;
      var0.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepHeart.AssetPath", "UI/Custom/Aetherhaven/AetherWalk/" + var10002 + ".png");
      int var5 = lineStep(var1);
      PatchStyle var6 = var5 == 0 ? new PatchStyle(Value.of("Aetherhaven/AetherWalk/Clear.png")) : (new PatchStyle(Value.of(BadgeLineCrops.file(var5)))).setColor(Value.of(TIER_COLOURS[var4 - 1]));
      var0.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepLine.Background", var6);
      var0.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepLine.Anchor", lineAnchor(var5, var3));
      return var5;
   }

   static Anchor lineAnchor(int var0, boolean var1) {
      double var2 = var1 ? 1.1428571428571428 : (double)1.0F;
      int var4 = var1 ? -4 : 0;
      int[] var5 = var0 == 0 ? new int[]{0, 0, 56, 56} : BadgeLineCrops.of(var0);
      return anchor(var4 + (int)Math.round((double)var5[0] * var2), var4 + (int)Math.round((double)var5[1] * var2), (int)Math.round((double)var5[2] * var2), (int)Math.round((double)var5[3] * var2));
   }

   static double[] tip(double var0) {
      double[][] var2 = new double[][]{{(double)20.0F, 6.9}, {33.1, (double)20.0F}, {(double)20.0F, 33.1}, {6.9, (double)20.0F}};
      double var3 = Math.max((double)0.0F, Math.min(0.9999, var0)) * (double)4.0F;
      int var5 = (int)var3;
      double var6 = var3 - (double)var5;
      double[] var8 = var2[var5];
      double[] var9 = var2[(var5 + 1) % 4];
      double var10 = 1.4;
      return new double[]{(var8[0] + (var9[0] - var8[0]) * var6) * var10, (var8[1] + (var9[1] - var8[1]) * var6) * var10};
   }

   static double[] gemCentre(int var0) {
      double[][] var1 = new double[][]{{(double)20.0F, (double)8.5F}, {(double)31.5F, (double)20.0F}, {(double)20.0F, (double)31.5F}, {(double)8.5F, (double)20.0F}};
      double var2 = 1.4;
      return new double[]{var1[var0][0] * var2, var1[var0][1] * var2};
   }

   private static double ease3(double var0) {
      var0 = Math.max((double)0.0F, Math.min((double)1.0F, var0));
      return (double)1.0F - Math.pow((double)1.0F - var0, (double)3.0F);
   }

   static Gift tierFor(int var0) {
      if (var0 >= 5) {
         return DialogueFx.Gift.LOVE;
      } else if (var0 >= 3) {
         return DialogueFx.Gift.LIKE;
      } else {
         return var0 >= 0 ? DialogueFx.Gift.NEUTRAL : DialogueFx.Gift.DISLIKE;
      }
   }

   static int pending(PageManager var0) {
      try {
         Field var1 = ackField;
         if (var1 == null) {
            var1 = PageManager.class.getDeclaredField("customPageRequiredAcknowledgments");
            var1.setAccessible(true);
            ackField = var1;
         }

         return ((AtomicInteger)var1.get(var0)).get();
      } catch (Throwable var2) {
         return 0;
      }
   }

   static boolean holdForAck(UUID var0, PageManager var1) {
      if (var0 != null && var1 != null && pending(var1) > 0) {
         long var2 = System.currentTimeMillis();
         Long var4 = (Long)WAIT.putIfAbsent(var0, var2);
         if (var4 == null) {
            return true;
         } else if (var2 - var4 > 250L) {
            WAIT.put(var0, var2);
            return false;
         } else {
            return true;
         }
      } else {
         if (var0 != null) {
            WAIT.remove(var0);
         }

         return false;
      }
   }

   private static void pump() {
      try {
         for(var var1 : List.of(MEET, GIFT)) {
            for(Card var3 : var1.values()) {
               try {
                  card(var3);
               } catch (Throwable var7) {
                  var3.done = true;
                  ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] title card / gift banner: " + String.valueOf(var7));
               }

               if (var3.done) {
                  var1.remove(var3.pr.getUuid(), var3);
               }
            }
         }

         for(var var11 : SPARKLES.entrySet()) {
            try {
               twinkle((UUID)var11.getKey(), (Sparkle)var11.getValue());
            } catch (Throwable var6) {
               SPARKLES.remove(var11.getKey());
               ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] sparkle: " + String.valueOf(var6));
            }
         }

         for(P var12 : FX.values()) {
            try {
               step(var12);
            } catch (Throwable var5) {
               var12.done = true;
               ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] heart pop: " + String.valueOf(var5));
            }

            if (var12.done) {
               FX.remove(var12.pr.getUuid(), var12);
            }
         }
      } catch (Throwable var8) {
         if (!pumpWarned) {
            pumpWarned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] title cards / hearts pump (first occurrence shown; the pump keeps running): " + String.valueOf(var8));
         }
      }

   }

   private static Anchor anchor(Integer var0, Integer var1, Integer var2, Integer var3) {
      Anchor var4 = new Anchor();
      if (var0 != null) {
         var4.setLeft(Value.of(var0));
      }

      if (var1 != null) {
         var4.setTop(Value.of(var1));
      }

      if (var2 != null) {
         var4.setWidth(Value.of(var2));
      }

      if (var3 != null) {
         var4.setHeight(Value.of(var3));
      }

      return var4;
   }

   static double visibility(long var0, long var2) {
      if (var0 < 0L) {
         return (double)-2.0F;
      } else if (var0 < 480L) {
         return ease((double)var0 / (double)480.0F);
      } else if (var0 < 480L + var2) {
         return (double)1.0F;
      } else {
         long var4 = var0 - 480L - var2;
         return var4 < 480L ? (double)1.0F - ease((double)var4 / (double)480.0F) : (double)-1.0F;
      }
   }

   private static void card(Card var0) {
      long var1 = System.currentTimeMillis();
      CustomUIPage var3 = var0.pm.getCustomPage();
      if (!DialogueStyle.isDialogue(var3)) {
         var0.done = true;
      } else if (!holdForAck(var0.pr.getUuid(), var0.pm)) {
         long var4 = var1 - var0.start;
         long var6 = var0.meet ? 2600L : 2800L;
         double var8 = visibility(var4, var6);
         if (var8 != (double)-2.0F) {
            if (var0.meet && var8 == (double)-1.0F) {
               long var19 = var4 - (480L + var6 + 480L);
               int var20 = '썐' + (int)Math.min(var19 / 33L, 1000L);
               if (var20 != var0.lastStep) {
                  UICommandBuilder var23 = new UICommandBuilder();
                  if (var0.lastStep < 50000) {
                     var23.set("#AWMeet.Visible", false);
                  }

                  var0.lastStep = var20;
                  double var27 = Math.min((double)1.0F, (double)var19 / (double)600.0F);
                  tagStep(var23, ease(var27), (double)1.0F - Math.pow((double)1.0F - var27, (double)3.0F), DialogueStyle.nameLeft(var0.pr.getUuid()), DialogueStyle.glyphName(var0.pr.getUuid()));
                  if (var27 >= (double)1.0F) {
                     DialogueJob.restore(var23, var0.pr.getUuid());
                  }

                  if (var27 >= (double)1.0F) {
                     var0.done = true;
                  }

                  var0.pm.updateLegacyCustomPage(new CustomPage(var3.getClass().getName(), false, false, var3.getLifetime(), var23.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
               }
            } else {
               int var10 = var8 < (double)0.0F ? -1 : (var4 < 480L ? (int)(var4 / 33L) : (var4 >= 480L + var6 ? 1000 + (int)((var4 - 480L - var6) / 33L) : 900 + (int)Math.min(5L, (var4 - 480L) / 400L)));
               if (var10 != var0.lastStep) {
                  boolean var11 = var0.lastStep == -99;
                  var0.lastStep = var10;
                  UICommandBuilder var12 = new UICommandBuilder();
                  if (var0.meet) {
                     if (var11) {
                        var12.set("#AWMeet #AWMeetName.Text", var0.name);
                        var0.glyphs = NameFont.supports(var0.name);
                        var12.set("#AWMeet #AWMeetName.Visible", !var0.glyphs);
                        var12.set("#AWMeet #AWMeetGlyphRow.Visible", var0.glyphs);
                        if (var0.glyphs) {
                           NameFont.show(var12, "#AWMeet #AWMeetGlyphRow #AWMeetGlyphs", "AWM", var0.name, (double)32.0F, (double)450.0F, 50, mix("#262523", "#ffffff", var8));
                        }

                        var12.set("#AWMeet #AWMeetJob.Text", var0.job == null ? "" : var0.job);
                        var12.set("#AWMeet #AWMeetJob.Visible", var0.job != null);
                     }

                     int var13 = tex(var8);
                     var12.set("#AWMeet.Visible", var8 > 0.02);
                     var12.setObject("#AWMeet #AWMeetBox.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/MeetGlow_a" + var13 + ".png")));
                     var12.setObject("#AWMeet #AWMeetRuleL.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/RuleL_a" + var13 + ".png")));
                     var12.setObject("#AWMeet #AWMeetRuleD.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/RuleDia_a" + var13 + ".png")));
                     var12.setObject("#AWMeet #AWMeetRuleR.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/RuleR_a" + var13 + ".png")));
                     var12.set("#AWMeet #AWMeetName.Style.TextColor", mix("#24211b", "#f3e5c5", var8));
                     if (var0.glyphs && !var11) {
                        String var14 = var8 >= 0.999 ? "#ffffff" : mix("#262523", "#ffffff", var8);
                        if (var8 >= 0.999 || !Objects.equals(var14, var0.lastTint)) {
                           NameFont.tint(var12, "#AWMeet #AWMeetGlyphRow #AWMeetGlyphs", "AWM", var0.name, var14);
                           var0.lastTint = var14;
                        }
                     }

                     var12.set("#AWMeet #AWMeetJob.Style.TextColor", mix("#1f1d18", "#beb08c", var8));
                     double var24 = Math.min((double)1.0F, Math.max((double)0.0F, (double)var4 / (double)480.0F));
                     double var16 = (double)1.0F - Math.pow((double)1.0F - var24, (double)3.0F);
                     var12.setObject("#AWMeet.Anchor", anchorB(0, 0, 290 + (int)Math.round((double)14.0F * var16), 136));
                  } else {
                     if (var11) {
                        Item var21 = null;

                        try {
                           var21 = (Item)Item.getAssetMap().getAsset(var0.item);
                        } catch (Throwable var18) {
                        }

                        Message var25 = var0.name != null ? Message.raw(var0.name) : (var21 != null ? var21.getTranslationMessage() : Message.raw(String.valueOf(var0.item)));
                        if (var0.count > 1) {
                           var25 = Message.join(var25, Message.raw("  x" + var0.count));
                        }

                        var12.set("#AWGiftLayer #AWGiftCol #AWGift #AWGiftText #AWGiftName.TextSpans", var25);
                        var12.set("#AWGiftLayer #AWGiftCol #AWGift #AWGiftText #AWGiftTop.Text", var0.job == null ? "You gave" : var0.job);
                        String var15 = var21 == null ? null : var21.getIcon();
                        if (var15 != null && !var15.isBlank()) {
                           var12.set("#AWGiftLayer #AWGiftCol #AWGift #AWGiftRing #AWGiftIcon.AssetPath", var15);
                        }
                     }

                     if (var8 < (double)0.0F) {
                        var12.set("#AWGiftLayer #AWGiftCol #AWGift.Visible", false);
                        var0.done = true;
                     } else {
                        int var22 = tex(var8);
                        var12.set("#AWGiftLayer #AWGiftCol #AWGift.Visible", var8 > 0.02);
                        var12.setObject("#AWGiftLayer #AWGiftCol #AWGift.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/GiftPlate_a" + var22 + ".png"), Value.of(14)));
                        var12.setObject("#AWGiftLayer #AWGiftCol #AWGift #AWGiftRing.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/GiftRing_a" + var22 + ".png")));
                        var12.set("#AWGiftLayer #AWGiftCol #AWGift #AWGiftRing #AWGiftIcon.Visible", var8 >= 0.6);
                        var12.set("#AWGiftLayer #AWGiftCol #AWGift #AWGiftText #AWGiftTop.Style.TextColor", mix("#1f1d18", "#beb08c", var8));
                        var12.set("#AWGiftLayer #AWGiftCol #AWGift #AWGiftText #AWGiftName.Style.TextColor", mix("#24211b", "#f3e5c5", var8));
                        int var26;
                        if (var4 < 480L) {
                           double var28 = (double)var4 / (double)480.0F;
                           var26 = (int)Math.round((double)-48.0F * Math.pow((double)1.0F - var28, (double)3.0F));
                        } else if (var4 < 480L + var6) {
                           var26 = 0;
                        } else {
                           double var29 = Math.min((double)1.0F, (double)(var4 - 480L - var6) / (double)480.0F);
                           var26 = (int)Math.round((double)-24.0F * var29 * var29);
                        }

                        var12.setObject("#AWGiftLayer #AWGiftCol #AWGift.Anchor", anchor(var26, 0, 360, 64));
                     }
                  }

                  var0.pm.updateLegacyCustomPage(new CustomPage(var3.getClass().getName(), false, false, var3.getLifetime(), var12.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
               }
            }
         }
      }
   }

   private static Anchor anchorB(int var0, int var1, int var2, int var3) {
      Anchor var4 = new Anchor();
      var4.setLeft(Value.of(var0));
      var4.setRight(Value.of(var1));
      var4.setBottom(Value.of(var2));
      var4.setHeight(Value.of(var3));
      return var4;
   }

   private static void step(P var0) {
      long var1 = System.currentTimeMillis();
      if (var1 >= var0.start) {
         CustomUIPage var3 = var0.pm.getCustomPage();
         if (!DialogueStyle.isDialogue(var3)) {
            var0.done = true;
         } else if (!holdForAck(var0.pr.getUuid(), var0.pm)) {
            UICommandBuilder var4 = new UICommandBuilder();
            boolean var5 = false;
            Plan var6 = var0.n > 0 && var0.from >= 0 && var0.to > var0.from ? plan(var0.from, var0.to, var0.n) : null;
            long var7 = var1 - var0.start;
            long var9 = var6 == null ? var7 : (var0.gemsSent ? var7 - var0.lag : Math.min(var7, 727L));
            if (var0.lastStep < 0) {
               var0.pop = var6 == null || var0.gift != null;
               if (var0.pop) {
                  String var11 = var0.gift == DialogueFx.Gift.LOVE ? "PopLove" : (var0.gift == DialogueFx.Gift.NEUTRAL ? "PopDots" : (var0.gift == DialogueFx.Gift.DISLIKE ? "PopStorm" : "PopHeart"));
                  var4.set("#AWPopLayer #AWPopCol #AWPop #AWPopIcon.AssetPath", "UI/Custom/Aetherhaven/AetherWalk/" + var11 + ".png");
                  String var12 = var6 != null ? "" : (var0.delta > 0 ? "+" + var0.delta : (var0.delta < 0 ? String.valueOf(var0.delta) : ""));
                  var4.set("#AWPopLayer #AWPopCol #AWPop #AWPopText.Text", var12);
                  var4.set("#AWPopLayer #AWPopCol #AWPop #AWPopText.Style.TextColor", var0.delta < 0 ? "#a99fc0" : "#ff9ec7");
                  var4.setObject("#AWPopLayer #AWPopCol #AWPop.Anchor", anchor(8, 0, 180, 30));
                  var4.set("#AWPopLayer #AWPopCol #AWPop.Visible", true);
               }

               if (var0.gift != null) {
                  String var30 = var0.gift == DialogueFx.Gift.LOVE ? "BadgeGlowLove" : (var0.gift == DialogueFx.Gift.LIKE ? "BadgeGlowLike" : (var0.gift == DialogueFx.Gift.DISLIKE ? "BadgeGlowSad" : null));
                  if (var30 != null) {
                     var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/" + var30 + ".png")));
                  }
               }

               var0.lastStep = 0;
               var5 = true;
            }

            long var31 = 170L;
            if (var6 != null) {
               for(int var13 = 0; var13 < var6.n; ++var13) {
                  int[] var14 = gemAt(var6, var13, var9);
                  String var15 = var14 == null ? "-" : var14[0] + "," + var14[1] + "," + var14[2];
                  if (!var15.equals(var0.gemKey[var13])) {
                     var0.gemKey[var13] = var15;
                     String var16 = "#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepPt" + var13;
                     if (var14 == null) {
                        if (var0.gemOn[var13]) {
                           var4.set(var16 + ".Visible", false);
                        }

                        var0.gemOn[var13] = false;
                     } else {
                        if (!var0.gemOn[var13]) {
                           var4.setObject(var16 + ".Background", (new PatchStyle(Value.of("Aetherhaven/AetherWalk/PointGem.png"))).setColor(Value.of(TIER_COLOURS[Math.max(1, tierOf((double)var6.pv[var13])) - 1])));
                           var4.set(var16 + ".Visible", true);
                           var0.gemOn[var13] = true;
                        }

                        var4.setObject(var16 + ".Anchor", anchor(var14[0] - var14[2] / 2, var14[1] - var14[2] / 2, var14[2], var14[2]));
                     }

                     var5 = true;
                  }
               }

               if (!var0.gemsSent) {
                  for(int var32 = 0; var32 < var6.n; ++var32) {
                     if (var0.gemOn[var32]) {
                        var0.gemsSent = true;
                     }
                  }

                  if (var0.gemsSent) {
                     var0.lag = var7 - var9;
                  }
               }

               if (var0.gemsSent) {
                  for(int var33 = 0; var33 < var6.n; ++var33) {
                     if (!var0.popPlayed[var33] && var9 >= var6.land[var33]) {
                        var0.popPlayed[var33] = true;
                        DialogueSound.play(var0.pr, DialogueSound.pop(var6.pitch[var33]));
                     }

                     if (var6.cross[var33] > 0 && !var0.lvlPlayed[var33] && var9 >= var6.land[var33] + 140L) {
                        var0.lvlPlayed[var33] = true;
                        DialogueSound.play(var0.pr, "AetherWalk_LevelUp");
                     }
                  }
               }

               if (!var0.filled && var0.gemsSent) {
                  boolean var34 = var9 >= var6.end;
                  FillFrame var40 = var34 ? null : fillAt(var6, var9);
                  double var43 = var34 ? (double)var6.to : var40.v;
                  int var17 = tierOf(var43);
                  double var18 = var17 == 0 ? (double)0.0F : (var43 - (double)((var17 - 1) * 25)) / (double)25.0F;
                  double[] var20 = tip(var18);
                  int var21 = (int)Math.round(var20[0] - (double)7.0F);
                  int var22 = (int)Math.round(var20[1] - (double)7.0F);
                  boolean var23 = !var34 && var40.spark && var17 > 0;
                  int var24 = var34 ? -1 : var40.gem;
                  int var25 = var34 ? 0 : var40.level;
                  boolean var26 = !var34 && bump(var6, var9);
                  String var10000 = var43 >= (double)100.0F ? "M" : var17 + ":" + lineStep(var43);
                  String var27 = var10000 + (var23 ? "|" + var21 + "," + var22 : "") + (var24 >= 0 ? "|g" + var24 + var25 : "") + (var26 ? "|B" : "");
                  if (!var27.equals(var0.lastKey)) {
                     var0.lineN = drawBadgeStep(var4, var43, var26);
                     if (var26 != var0.bigNow) {
                        byte var28 = -4;
                        var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepHeart.Anchor", var26 ? anchor(Integer.valueOf(var28), Integer.valueOf(var28), 64, 64) : anchor(0, 0, 56, 56));
                        var0.bigNow = var26;
                     }

                     var4.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepSpark.Visible", var23);
                     if (var23) {
                        var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepSpark.Anchor", anchor(var21, var22, 14, 14));
                     }

                     var4.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepGemFlash.Visible", var24 >= 0);
                     if (var24 >= 0) {
                        double[] var55 = gemCentre(var24);
                        var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepGemFlash.Anchor", anchor((int)Math.round(var55[0] - (double)12.0F), (int)Math.round(var55[1] - (double)12.0F), 24, 24));
                        var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepGemFlash.Background", (new PatchStyle(Value.of("Aetherhaven/AetherWalk/BadgeGemFlash_" + Math.max(1, var25) + ".png"))).setColor(Value.of(TIER_COLOURS[var24])));
                     }

                     var0.lastKey = var27;
                     var5 = true;
                  }

                  if (var34) {
                     var0.filled = true;
                     if (var6.to >= 100) {
                        stillStars(var4, true);
                        var5 = true;
                     }
                  }
               }
            } else {
               if (var0.from >= 0 && !var0.filled) {
                  int var35 = var0.from;
                  int var41 = Math.max(var0.from, var0.to);
                  boolean var44 = var9 >= fillLength(var35, var41);
                  FillFrame var45 = var44 ? null : fillAt(var35, var41, var9);
                  double var47 = var44 ? (double)var41 : var45.v;
                  int var19 = tierOf(var47);
                  double var48 = var19 == 0 ? (double)0.0F : (var47 - (double)((var19 - 1) * 25)) / (double)25.0F;
                  double[] var49 = tip(var48);
                  int var50 = (int)Math.round(var49[0] - (double)7.0F);
                  int var51 = (int)Math.round(var49[1] - (double)7.0F);
                  boolean var52 = !var44 && var45.spark && var19 > 0;
                  int var53 = var44 ? -1 : var45.gem;
                  int var54 = var44 ? 0 : var45.level;
                  String var57 = var47 >= (double)100.0F ? "M" : var19 + ":" + lineStep(var47);
                  String var56 = var57 + (var52 ? "|" + var50 + "," + var51 : "") + (var53 >= 0 ? "|g" + var53 + var54 : "");
                  if (!var56.equals(var0.lastKey)) {
                     var0.lineN = drawBadgeStep(var4, var47, var0.bounced && !var0.unbounced);
                     var4.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepSpark.Visible", var52);
                     if (var52) {
                        var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepSpark.Anchor", anchor(var50, var51, 14, 14));
                     }

                     var4.set("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepGemFlash.Visible", var53 >= 0);
                     if (var53 >= 0) {
                        double[] var29 = gemCentre(var53);
                        var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepGemFlash.Anchor", anchor((int)Math.round(var29[0] - (double)12.0F), (int)Math.round(var29[1] - (double)12.0F), 24, 24));
                        var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepGemFlash.Background", (new PatchStyle(Value.of("Aetherhaven/AetherWalk/BadgeGemFlash_" + Math.max(1, var54) + ".png"))).setColor(Value.of(TIER_COLOURS[var53])));
                     }

                     var0.lastKey = var56;
                     var5 = true;
                  }

                  if (var44) {
                     var0.filled = true;
                     if (var41 >= 100) {
                        stillStars(var4, true);
                        var5 = true;
                     }
                  }
               }

               if (var0.from >= 0) {
                  var31 = Math.max(170L, fillLength(var0.from, Math.max(var0.from, var0.to)) - 120L);
               }

               if (!var0.bounced && var9 >= var31) {
                  byte var36 = -4;
                  var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepHeart.Anchor", anchor(Integer.valueOf(var36), Integer.valueOf(var36), 64, 64));
                  if (var0.lineN > 0) {
                     var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepLine.Anchor", lineAnchor(var0.lineN, true));
                  }

                  var0.bounced = true;
                  var5 = true;
               } else if (var0.bounced && !var0.unbounced && var9 >= var31 + 180L) {
                  var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepHeart.Anchor", anchor(0, 0, 56, 56));
                  if (var0.lineN > 0) {
                     var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame #RepLine.Anchor", lineAnchor(var0.lineN, false));
                  }

                  var0.unbounced = true;
                  var5 = true;
               }
            }

            if (!var0.flashOff && var0.gift != null && var9 >= 900L) {
               var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/Clear.png")));
               var0.flashOff = true;
               var5 = true;
            }

            if (var0.pop) {
               int var37 = (int)Math.min(48L, var9 / 40L);
               if (var37 != var0.lastStep) {
                  double var42 = Math.min((double)1.0F, (double)var9 / (double)1950.0F);
                  double var46 = (double)1.0F - Math.pow((double)1.0F - var42, (double)3.0F);
                  var4.setObject("#AWPopLayer #AWPopCol #AWPop.Anchor", anchor(8, -((int)Math.round((double)40.0F * var46)), 180, 30));
                  var0.lastStep = var37;
                  var5 = true;
               }
            }

            boolean var38 = var0.from < 0 || var0.filled;
            if (var6 == null) {
               var38 &= !var0.bounced || var0.unbounced;
            } else {
               var38 &= var9 >= var6.end + 60L;
            }

            if ((!var0.pop || var9 >= 1950L) && var38) {
               if (var0.pop) {
                  var4.set("#AWPopLayer #AWPopCol #AWPop.Visible", false);
               }

               if (var0.gift != null && !var0.flashOff) {
                  var4.setObject("#DialoguePanel #DialogueFill #HeaderRow #RepHeartFrame.Background", new PatchStyle(Value.of("Aetherhaven/AetherWalk/Clear.png")));
               }

               var0.done = true;
               var5 = true;
            }

            if (var5) {
               var0.pm.updateLegacyCustomPage(new CustomPage(var3.getClass().getName(), false, false, var3.getLifetime(), var4.getCommands(), UIEventBuilder.EMPTY_EVENT_BINDING_ARRAY));
            }

         }
      }
   }

   static enum Gift {
      LOVE,
      LIKE,
      NEUTRAL,
      DISLIKE;
   }

   private static final class P {
      PlayerRef pr;
      PageManager pm;
      long start;
      int delta;
      Gift gift;
      int lastStep = -1;
      boolean bounced;
      boolean unbounced;
      boolean flashOff;
      boolean done;
      volatile int from = -1;
      volatile int to = -1;
      String lastKey;
      boolean filled;
      int lineN;
      int n;
      boolean pop = true;
      boolean bigNow;
      final String[] gemKey = new String[10];
      final boolean[] gemOn = new boolean[10];
      boolean gemsSent;
      long lag;
      final boolean[] popPlayed = new boolean[10];
      final boolean[] lvlPlayed = new boolean[10];
   }

   private static final class Card {
      PlayerRef pr;
      PageManager pm;
      boolean meet;
      long start;
      String name;
      String job;
      String item;
      int count;
      int lastStep = -99;
      boolean done;
      boolean glyphs;
      String lastTint;
   }

   private static final class RepSeen {
      int rep = -1;
      int prev = -1;
      long at;
   }

   private static final class Sparkle {
      PageManager pm;
      String lastKey;
      volatile long quietUntil;
   }

   static final class FillFrame {
      double v;
      boolean spark;
      int gem = -1;
      int level;
   }

   static final class Plan {
      int n;
      int from;
      int to;
      int[] pv;
      int[] cross;
      long[] land;
      long[] spawn;
      int[] pitch;
      int[] rx;
      int[] ry;
      long end;
   }
}
