package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.dialogue.DialogueCatalog;
import com.hexvane.aetherhaven.dialogue.data.DialogueChoiceDefinition;
import com.hexvane.aetherhaven.dialogue.data.DialogueNodeDefinition;
import com.hexvane.aetherhaven.dialogue.data.DialogueTreeDefinition;
import com.hexvane.aetherhaven.speech.DialogueMessagePlainText;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.townsfolk.TownsfolkProgress;
import com.hexvane.aetherhaven.ui.DialoguePage;
import com.hexvane.aetherhaven.villager.AetherhavenRoleLabels;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.protocol.IntParamValue;
import com.hypixel.hytale.protocol.LongParamValue;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.StringParamValue;
import com.hypixel.hytale.protocol.packets.interface_.Notification;
import com.hypixel.hytale.protocol.packets.interface_.ServerMessage;
import com.hypixel.hytale.protocol.packets.interface_.ShowEventTitle;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent2D;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D;
import com.hypixel.hytale.protocol.packets.world.SpawnParticleSystem;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.joml.Vector3d;

final class TalkLife {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String EMOTE_PREFIX = "AetherWalk_Emote_";
   private static final String AH_EMOTION = "Aetherhaven_Emotion_";
   static final Map<UUID, Talk> BY_PLAYER = new ConcurrentHashMap<>();
   static final Map<Ref<EntityStore>, Talk> BY_NPC = new ConcurrentHashMap<>();
   private static volatile Field fNpc;
   private static volatile Field fNode;
   private static volatile Field fClip;
   private static volatile Field fTree;
   private static volatile Field fCatalog;
   private static volatile Field fNodeClip;
   private static volatile boolean reflectBroken;
   private static volatile WeakReference<Object> tunedCatalog = new WeakReference<>((Object)null);
   private static Path metFile;
   private static final Properties MET = new Properties();
   private static final Pattern GASP = Pattern.compile("^\\W*(oh my|whoa|wow|my goodness|goodness|no way|incredible|amazing|my word|by the stars|look at that)\\b|\\?!|!!", 2);
   private static final Pattern LAUGH = Pattern.compile("^\\W*(ha|haha|hah|heh|hehe|ho ho|hooray|yay|wonderful|splendid|fantastic|excellent|brilliant|marvell?ous|delightful|perfect|lovely)\\b|\\b(haha|hehe|ho ho)\\b", 2);
   private static final Pattern SIGH = Pattern.compile("^\\W*(sigh|alas|oh well|sadly|unfortunately|sorry|i suppose|fair enough)\\b|\\bsigh\\b", 2);
   private static final Pattern GRUMBLE = Pattern.compile("^\\W*(hmph|humph|nonsense|ugh|speak plainly|not now|go away|leave me)\\b|\\b(hmph|humph|how dare)\\b", 2);
   private static final Set<String> NEIGHBOUR_MOODS = Set.of("heart", "star", "sigh", "angry", "gloom", "surprise");
   private static final Pattern ID_DONE = Pattern.compile("(^|_)(done|finish|finished|won|perfect|complete|completed|turnin)(_|$)");
   private static final Pattern ID_START = Pattern.compile("(^|_)(accepted|started|welcome)(_|$)");
   private static final Pattern ID_SIGH = Pattern.compile("(^|_)(abandoned|cancelled|canceled|failed|lost|declined)(_|$)");
   private static volatile Map<String, String[]> table;
   private static int logged;
   static final long EMOTE_REPEAT_MS = 9000L;
   static final Set<String> SOUNDED = Set.of("Star", "Gloom", "Sigh", "Angry");
   private static final Map<String, Integer> SOUND_IDX = new ConcurrentHashMap<>();
   private static final String[] ALL = new String[]{"Gloom", "Surprise", "Angry", "Sigh", "Heart", "Star"};
   private static final Map<UUID, Long> QUIET = new ConcurrentHashMap<>();
   private static final Set<UUID> HELD_BYPASS = ConcurrentHashMap.newKeySet();
   static final int HOLD_TRIES = 30;
   static final long HOLD_MS = 100L;
   private static final String[] WANDER = new String[]{"Tourist", "Visitor", "Traveler", "Drifter", "Wanderer", "Wayfarer", "Passerby", "Nomad", "Roamer", "Pilgrim", "Vagabond", "Sightseer", "Newcomer", "Stranger", "Rambler"};

   private TalkLife() {
   }

   static void player(UUID var0, PlayerRef var1, Player var2, Vector3d var3, Ref<EntityStore> var4, Store<EntityStore> var5) {
      CustomUIPage var6 = var2 == null ? null : var2.getPageManager().getCustomPage();
      Ref<EntityStore> var10000;
      if (var6 instanceof DialoguePage var8) {
         var10000 = npcOf(var8);
      } else {
         var10000 = null;
      }

      var var7 = var10000;
      if (var7 != null && var7.isValid()) {
         DialoguePage var30 = (DialoguePage)var6;
         Talk var9 = (Talk)BY_PLAYER.computeIfAbsent(var0, Talk::new);
         long var10 = System.currentTimeMillis();
         var9.pr = var1;
         if (var9.npc != var7) {
            if (var9.npc == null) {
               DialogueSound.play(var1, "AetherWalk_Dialogue_Open");
            }

            if (var9.npc != null) {
               BY_NPC.remove(var9.npc, var9);
            }

            var9.npc = var7;
            var9.startedAt = var10;
            var9.meetChecked = false;
            var9.newLine = true;
            var9.job = DialogueJob.read(var7, var5);
            if (var9.job == null) {
               try {
                  String var12 = var1 != null && var1.getLanguage() != null ? var1.getLanguage() : "en-US";
                  String var13 = job(var9, var30, var5, var12);
                  if (var13 != null && !var13.equalsIgnoreCase("visitor") && !var13.equalsIgnoreCase("tourist")) {
                     String var14 = null;

                     try {
                        TownVillagerBinding var15 = (TownVillagerBinding)var5.getComponent(var7, TownVillagerBinding.getComponentType());
                        var14 = var15 == null ? null : var15.getKind();
                     } catch (Throwable var27) {
                     }

                     var9.job = new DialogueJob.Info(var13.toUpperCase(Locale.ROOT), DialogueJob.keyForVillager(var14, var13), -1, (String)null);
                  }
               } catch (Throwable var28) {
               }
            }

            var9.jobPushed = false;
            firstCheck(var9, var5);

            try {
               String var31 = var9.title != null ? var9.title : titleFor(var7, var5);
               if (var31 != null && var9.job != null && var9.job.level() > 0 && !"Adventurer".equals(var31)) {
                  var31 = null;
               }

               if (var31 != null) {
                  String var33 = var9.job == null ? null : var9.job.key();
                  if (var33 == null) {
                     TownVillagerBinding var36 = (TownVillagerBinding)var5.getComponent(var7, TownVillagerBinding.getComponentType());
                     var33 = DialogueJob.keyForVillager(var36 == null ? null : var36.getKind(), (String)null);
                  }

                  if (var33 == null) {
                     var33 = "Adventurer".equals(var31) ? "v:adventurer" : "v:wanderer";
                  }

                  var9.job = new DialogueJob.Info(var31.toUpperCase(Locale.ROOT), var33, -1, (String)null);
               }
            } catch (Throwable var26) {
            }

            HytaleLogger.Api var42 = (HytaleLogger.Api)LOG.atInfo();
            String var10001 = var9.job == null ? "none" : var9.job.word() + " " + var9.job.key() + " lv " + var9.job.level();
            var42.log("[Aetherfolk] job line: " + var10001 + " | " + whoIs(var7, var5));
         }

         if (!BY_NPC.containsKey(var7)) {
            Voice.clear(var7);
         }

         boolean var43;
         label223: {
            BY_NPC.put(var7, var9);
            var9.pr = var1;
            var9.seen = var10;
            Object var32 = get(fTree, var30);
            if (var32 instanceof DialogueTreeDefinition) {
               DialogueTreeDefinition var34 = (DialogueTreeDefinition)var32;
               if (var34.getId() != null && var34.getId().startsWith("aetherwalk_neighbour_")) {
                  var43 = true;
                  break label223;
               }
            }

            var43 = false;
         }

         var9.neighbour = var43;
         if (var9.neighbour) {
            NeighbourTalk.touch(var0);
         }

         double var35 = (double)1.5F;

         try {
            var35 = (double)ModelComponent.getEyeHeight(var4, var5) * 0.95;
         } catch (Throwable var25) {
         }

         var9.px = var3.x;
         var9.py = var3.y + var35;
         var9.pz = var3.z;
         TransformComponent var37 = (TransformComponent)var5.getComponent(var7, TransformComponent.getComponentType());
         if (var37 != null) {
            Vector3d var16 = var37.getPosition();
            var9.nx = var16.x;
            var9.ny = var16.y;
            var9.nz = var16.z;
         }

         ModelComponent var38 = (ModelComponent)var5.getComponent(var7, ModelComponent.getComponentType());
         if (var38 != null) {
            try {
               var9.npcEye = var38.getModel().getEyeHeight();
            } catch (Throwable var24) {
            }
         }

         tune(var30);
         if (var9.newLine) {
            var9.newLine = false;
            String var17 = (String)get(fNode, var30);
            String var18 = (String)get(fClip, var30);
            String var19 = null;
            Object var20 = get(fTree, var30);
            if (var20 instanceof DialogueTreeDefinition) {
               DialogueTreeDefinition var21 = (DialogueTreeDefinition)var20;
               if (var17 != null) {
                  DialogueNodeDefinition var22 = var21.getNode(var17);
                  if (var22 != null) {
                     var19 = var22.getText();
                  }
               }
            }

            if (var17 == null || !var17.equals(var9.lastNode) || var10 - var9.lastEmoteAt >= 600L) {
               var9.lastNode = var17;
               var9.lastEmoteAt = var10;
               String var40 = english(var19);
               emote(var9, var17, var18, var19, var40, var5);
               thinkGlance(var9, var18, var40, var10);
               if (var20 instanceof DialogueTreeDefinition) {
                  DialogueTreeDefinition var41 = (DialogueTreeDefinition)var20;
                  if (var41.getId() != null && var41.getId().startsWith("aetherwalk_neighbour_")) {
                     TalkMouth.line(var7, var18, var40, var5);
                     KweebecVoice.line(var7, var17, var18, var40, var5);
                  }
               }

               giftBanner(var9, var17);
               if (giftMoment(var17)) {
                  DialogueSound.play(var9.pr, "AetherWalk_Dialogue_Gift");
               }
            }
         }

         if (!var9.jobPushed && var10 - var9.startedAt > 120L) {
            if (var10 - var9.startedAt > 4000L) {
               var9.jobPushed = true;
            }

            boolean var39 = var9.firstMeet && !var9.meetChecked || DialogueFx.meetCardActive(var0);

            try {
               if (!var39 && DialogueJob.has(var0)) {
                  var9.jobPushed = true;
                  DialogueJob.push(var2.getPageManager(), var9.job, DialogueStyle.heartShown(var0), DialogueStyle.glyphName(var0));
               }
            } catch (Throwable var23) {
               ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] job line: " + String.valueOf(var23));
            }
         }

         if (!var9.meetChecked && var9.firstMeet && var10 - var9.startedAt > 250L) {
            meet(var9, var30, var5);
         }

      } else {
         Talk var29 = (Talk)BY_PLAYER.get(var0);
         if (var29 != null) {
            DialogueSound.play(var29.pr, "AetherWalk_Dialogue_Close");
         }

         if (var29 != null && var2 != null) {
            DialogueFarewell.left(var1, var2.getPageManager(), var29.npc);
         }

         end(var0);
      }
   }

   static void end(UUID var0) {
      Talk var1 = (Talk)BY_PLAYER.remove(var0);
      if (var1 != null && var1.npc != null) {
         BY_NPC.remove(var1.npc, var1);
         TalkMouth.end(var1.npc);
      }

   }

   static void lineShown(UUID var0) {
      Talk var1 = (Talk)BY_PLAYER.get(var0);
      if (var1 != null) {
         var1.newLine = true;
      }

   }

   private static Ref<EntityStore> npcOf(DialoguePage var0) {
      if (!reflect()) {
         return null;
      } else {
         return var0.getNpcRef();
      }
   }

   private static boolean reflect() {
      if (reflectBroken) {
         return false;
      } else if (fNpc != null) {
         return true;
      } else {
         try {
            Field var0 = DialoguePage.class.getDeclaredField("npcRef");
            Field var1 = DialoguePage.class.getDeclaredField("nodeId");
            Field var2 = DialoguePage.class.getDeclaredField("pendingSpeechClip");
            Field var3 = DialoguePage.class.getDeclaredField("tree");
            Field var4 = DialoguePage.class.getDeclaredField("catalog");
            Field var5 = DialogueNodeDefinition.class.getDeclaredField("speechClip");

            for(Field var9 : new Field[]{var0, var1, var2, var3, var4, var5}) {
               var9.setAccessible(true);
            }

            fNode = var1;
            fClip = var2;
            fTree = var3;
            fCatalog = var4;
            fNodeClip = var5;
            fNpc = var0;
            return true;
         } catch (Throwable var10) {
            reflectBroken = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] conversation details not readable (" + String.valueOf(var10) + "): no head turning, emotes or voice moods in conversations");
            return false;
         }
      }
   }

   private static Object get(Field var0, Object var1) {
      try {
         return var0 == null ? null : var0.get(var1);
      } catch (Throwable var3) {
         return null;
      }
   }

   static String moodFor(String var0, String var1) {
      if (var0 != null) {
         String var2 = var0.toLowerCase(Locale.ROOT);
         if (var2.equals("gift_love") || var2.equals("gift_love_birthday")) {
            return "Gasp";
         }

         if (var2.equals("gift_like") || var2.equals("gift_like_birthday")) {
            return "Laugh";
         }

         if (var2.equals("gift_dislike") || var2.equals("gift_dislike_birthday")) {
            return "Sigh";
         }

         if (var2.startsWith("gift_")) {
            return null;
         }

         if (ID_DONE.matcher(var2).find()) {
            return "Laugh";
         }

         if (ID_SIGH.matcher(var2).find()) {
            return "Sigh";
         }
      }

      if (var1 != null && !var1.isBlank()) {
         if (GRUMBLE.matcher(var1).find()) {
            return "Grumble";
         } else if (GASP.matcher(var1).find()) {
            return "Gasp";
         } else if (LAUGH.matcher(var1).find()) {
            return "Laugh";
         } else if (SIGH.matcher(var1).find()) {
            return "Sigh";
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private static boolean generic(String var0) {
      return var0 == null || var0.isBlank() || var0.equalsIgnoreCase("talk") || var0.equalsIgnoreCase("agree");
   }

   private static void tune(DialoguePage var0) {
      if (AetherhavenWalkPlugin.config().dialogueMoods && Switches.npcs()) {
         Object var1 = get(fCatalog, var0);
         if (var1 instanceof DialogueCatalog) {
            DialogueCatalog var2 = (DialogueCatalog)var1;
            if (tunedCatalog.get() != var1) {
               tunedCatalog = new WeakReference<>(var1);
               int var3 = 0;
               int var4 = 0;

               try {
                  for(DialogueTreeDefinition var6 : var2.all().values()) {
                     var var7 = var6.getNodes();
                     if (var7 != null) {
                        HashMap<String, String> var8 = new HashMap<>();

                        for(var var10 : var7.entrySet()) {
                           DialogueNodeDefinition var11 = (DialogueNodeDefinition)var10.getValue();
                           if (var11 != null && generic(var11.getSpeechClip())) {
                              String[] var12 = var11.getText() == null ? null : (String[])table().get(var11.getText());
                              String var13 = var12 != null && var12[1] != null ? var12[1] : moodFor((String)var10.getKey(), english(var11.getText()));
                              if (var13 != null) {
                                 fNodeClip.set(var11, var13);
                                 var8.put((String)var10.getKey(), var13);
                                 ++var3;
                              }
                           }
                        }

                        if (!var8.isEmpty()) {
                           for(DialogueNodeDefinition var17 : var7.values()) {
                              List<DialogueChoiceDefinition> var18 = var17 == null ? null : var17.getChoices();
                              if (var18 != null) {
                                 for(DialogueChoiceDefinition var20 : var18) {
                                    if (var20 != null && var20.getNext() != null && (var20.getActions() == null || var20.getActions().isEmpty())) {
                                       String var14 = (String)var8.get(var20.getNext());
                                       if (var14 != null && generic(var20.getSpeechClip())) {
                                          var20.setSpeechClip(var14);
                                          ++var4;
                                       }
                                    }
                                 }
                              }
                           }
                        }
                     }
                  }

                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] voice moods: %d lines and %d choices now gasp, laugh, sigh or grumble", var3, var4);
               } catch (Throwable var15) {
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] voice moods not applied: " + String.valueOf(var15));
               }

               return;
            }
         }

      }
   }

   private static String english(String var0) {
      if (var0 != null && !var0.isBlank()) {
         try {
            String var1 = DialogueMessagePlainText.resolve(Message.translation(var0), "en-US");
            return var1 != null && !var1.equals(var0) ? var1 : null;
         } catch (Throwable var2) {
            return null;
         }
      } else {
         return null;
      }
   }

   static Map<String, String[]> table() {
      var var0 = table;
      if (var0 != null) {
         return var0;
      } else {
         HashMap<String, String[]> var1 = new HashMap<>();

         try {
            InputStream var2 = TalkLife.class.getResourceAsStream("/aetherwalk_dialogue_emotes.properties");

            try {
               if (var2 != null) {
                  Properties var3 = new Properties();
                  var3.load(new InputStreamReader(var2, StandardCharsets.UTF_8));

                  for(String var5 : var3.stringPropertyNames()) {
                     String[] var6 = var3.getProperty(var5).trim().split("\\|");
                     var1.put(var5, new String[]{var6[0].trim(), var6.length > 1 ? var6[1].trim() : null});
                  }
               }
            } catch (Throwable var8) {
               if (var2 != null) {
                  try {
                     var2.close();
                  } catch (Throwable var7) {
                     var8.addSuppressed(var7);
                  }
               }

               throw var8;
            }

            if (var2 != null) {
               var2.close();
            }
         } catch (Throwable var9) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] emote table not readable: " + String.valueOf(var9));
         }

         table = var1;
         return var1;
      }
   }

   static String[] emotesFor(String var0, String var1, String var2) {
      if (var2 != null) {
         String[] var3 = (String[])table().get(var2);
         if (var3 != null && var0 != null && !var0.toLowerCase(Locale.ROOT).startsWith("gift_")) {
            return new String[]{var3[0]};
         }
      }

      return emotesFor(var0, var1);
   }

   static String[] emotesFor(String var0, String var1) {
      if (var0 != null) {
         String var2 = var0.toLowerCase(Locale.ROOT);
         int var3 = var2.lastIndexOf("__");
         if (var2.startsWith("hello_") || var2.startsWith("about_") || var2.equals("about")) {
            String var4 = var3 < 0 ? "" : var2.substring(var3 + 2);
            if (NEIGHBOUR_MOODS.contains(var4)) {
               String[] var10000 = new String[1];
               char var10003 = Character.toUpperCase(var4.charAt(0));
               var10000[0] = var10003 + var4.substring(1);
               return var10000;
            }
         }

         if (var2.startsWith("gift_love")) {
            return new String[]{"Heart", "Star"};
         }

         if (var2.startsWith("gift_like")) {
            return new String[]{"Heart"};
         }

         if (var2.startsWith("gift_dislike")) {
            return new String[]{"Gloom"};
         }

         if (var2.startsWith("gift_neutral")) {
            return null;
         }

         if (var2.startsWith("rep_reward")) {
            return new String[]{"Heart"};
         }

         if (ID_DONE.matcher(var2).find() || ID_START.matcher(var2).find()) {
            return new String[]{"Star"};
         }

         if (ID_SIGH.matcher(var2).find()) {
            return new String[]{"Sigh"};
         }
      }

      if (var1 == null) {
         return null;
      } else {
         switch (var1.trim().toLowerCase(Locale.ROOT)) {
            case "gasp":
            case "surprise":
               return new String[]{"Surprise"};
            case "grumble":
            case "disagree":
               return new String[]{"Angry"};
            case "groan":
               return new String[]{"Gloom"};
            case "sigh":
            case "bored":
               return new String[]{"Sigh"};
            case "laugh":
            case "happy":
               return new String[]{"Star"};
            default:
               return null;
         }
      }
   }

   static boolean urgentMoment(String var0) {
      if (var0 == null) {
         return false;
      } else {
         String var1 = var0.toLowerCase(Locale.ROOT);
         return var1.startsWith("gift_") || var1.startsWith("rep_reward") || ID_DONE.matcher(var1).find() || ID_START.matcher(var1).find();
      }
   }

   static long emoteDelayMs(String var0, String var1, long var2) {
      if (!urgentMoment(var0) && var1 != null && !var1.isEmpty()) {
         long var4 = DialogueAnim.letterTimes(var1, Math.max(5L, var2))[var1.length() - 1];
         return Math.max(250L, Math.min(1100L, var4 * 3L / 10L));
      } else {
         return 0L;
      }
   }

   private static void emote(Talk var0, String var1, String var2, String var3, String var4, Store<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.dialogueEmotes && Switches.npcs()) {
         String[] var7 = emotesFor(var1, var2, var3);
         if (logged < 60) {
            ++logged;
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] conversation line: node=" + var1 + " voice=" + var2 + " emote=" + (var7 == null ? "none" : String.join("+", var7)));
         }

         if (var7 != null && var7.length != 0) {
            long var8 = System.currentTimeMillis();
            if (!var6.dialogueEmoteVariety || urgentMoment(var1) || !var7[0].equals(var0.lastEmoteName) || var8 - var0.lastEmoteNameAt >= 9000L) {
               var0.lastEmoteName = var7[0];
               var0.lastEmoteNameAt = var8;
               var var10 = var0.npc;
               World var11 = ((EntityStore)var5.getExternalData()).getWorld();
               long var12 = var6.dialogueEmoteDelay ? emoteDelayMs(var1, var4, var6.dialogueLetterMs) : 0L;
               if (var12 <= 0L) {
                  var11.execute(() -> spawn(var10, var7[0], var5));
               } else {
                  HytaleServer.get().getTaskScheduler().schedule(() -> var11.execute(() -> spawn(var10, var7[0], var5)), var12, TimeUnit.MILLISECONDS);
               }

               for(int var14 = 1; var14 < var7.length; ++var14) {
                  String var15 = var7[var14];
                  HytaleServer.get().getTaskScheduler().schedule(() -> var11.execute(() -> spawn(var10, var15, var5)), var12 + 750L * (long)var14, TimeUnit.MILLISECONDS);
               }

            }
         }
      }
   }

   static boolean thinkingLine(String var0, String var1) {
      String var2 = var0 == null ? "" : var0.toLowerCase(Locale.ROOT);
      if (!var2.equals("sigh") && !var2.equals("bored") && !var2.equals("groan")) {
         if (var1 == null) {
            return false;
         } else {
            String var3 = var1.strip();
            return var3.endsWith("?") || var3.endsWith("…") || var3.endsWith("...") || var3.startsWith("Hmm") || var3.startsWith("Well,") || var3.startsWith("Let me think");
         }
      } else {
         return true;
      }
   }

   private static void thinkGlance(Talk var0, String var1, String var2, long var3) {
      Config var5 = AetherhavenWalkPlugin.config();
      if (var5.dialogueThinkGlance && var5.dialogueHeadLook && Switches.npcs() && thinkingLine(var1, var2)) {
         long var6 = var3 + 350L;
         var0.glanceSign = ThreadLocalRandom.current().nextBoolean() ? (double)1.0F : (double)-1.0F;
         var0.glanceFrom = var6;
         var0.glanceUntil = var6 + 900L + ThreadLocalRandom.current().nextLong(500L);
      }
   }

   static void spawn(Ref<EntityStore> var0, String var1, ComponentAccessor<EntityStore> var2) {
      try {
         if (var0 == null || !var0.isValid()) {
            return;
         }

         TransformComponent var3 = (TransformComponent)var2.getComponent(var0, TransformComponent.getComponentType());
         if (var3 == null) {
            return;
         }

         Vector3d var4 = var3.getPosition();
         float var5 = 1.6F;
         ModelComponent var6 = (ModelComponent)var2.getComponent(var0, ModelComponent.getComponentType());
         if (var6 != null) {
            try {
               var5 = var6.getModel().getEyeHeight();
            } catch (Throwable var20) {
            }
         }

         double var7 = var4.x;
         double var9 = var4.y + (double)var5;
         double var11 = var4.z;
         boolean var13 = !"left".equals(AetherhavenWalkPlugin.config().dialogueEmoteSide);
         double var14;
         double var16;
         switch (var1) {
            case "Sigh":
               var14 = -0.34;
               var16 = -0.14;
               break;
            case "Heart":
               var14 = -0.3;
               var16 = 0.42;
               break;
            default:
               var14 = 0.31;
               var16 = 0.4;
         }

         if (!var13) {
            var14 = -var14;
         }

         World var18 = ((EntityStore)var2.getExternalData()).getWorld();
         int var19 = spawnAt(var18, var1, var7, var9, var11, var14, var16);
         if (logged < 60) {
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] emote " + var1 + " sent to " + var19 + " player(s)");
         }
      } catch (Throwable var21) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] emote " + var1 + " not shown: " + String.valueOf(var21));
      }

   }

   static int spawnAt(World var0, String var1, double var2, double var4, double var6, double var8, double var10) {
      String var12 = "AetherWalk_Emote_" + var1;
      int var13 = 0;
      int var14 = emoteSound(var1);

      for(PlayerRef var16 : var0.getPlayerRefs()) {
         try {
            if (var16 != null && var16.getTransform() != null) {
               Vector3d var17 = var16.getTransform().getPosition();
               double var18 = var2 - var17.x;
               double var20 = var6 - var17.z;
               if (!(var18 * var18 + var20 * var20 > (double)4096.0F)) {
                  double var22 = Math.hypot(var18, var20);
                  if (var22 < 0.001) {
                     var18 = (double)0.0F;
                     var20 = (double)-1.0F;
                     var22 = (double)1.0F;
                  }

                  var18 /= var22;
                  var20 /= var22;
                  double var24 = var2 + -var20 * var8 - var18 * (double)0.25F;
                  double var26 = var6 + var18 * var8 - var20 * (double)0.25F;
                  double var28 = var4 + var10;
                  Direction var30 = null;
                  if ("Sigh".equals(var1)) {
                     double var31 = var8 < (double)0.0F ? (double)-1.0F : (double)1.0F;
                     double var33 = var31 * -var20;
                     double var35 = var31 * var18;
                     double var37 = Math.atan2(-var33, -var35) + Math.toRadians(AetherhavenWalkPlugin.config().dialogueSighTurn);
                     var30 = new Direction((float)var37, 0.0F, 0.0F);
                  }

                  var16.getPacketHandler().writeNoCache(new SpawnParticleSystem(var12, (Integer)null, new Position(var24, var28, var26), var30, 1.0F, (Color)null, 0.0F));
                  if (var14 >= 0 && var22 < (double)24.0F) {
                     var16.getPacketHandler().writeNoCache(new PlaySoundEvent3D(var14, SoundCategory.SFX, (Integer)null, new Position(var24, var28, var26), 1.0F, 1.0F));
                  }

                  ++var13;
               }
            }
         } catch (Throwable var39) {
            ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] emote to one player: " + String.valueOf(var39));
         }
      }

      return var13;
   }

   static int emoteSound(String var0) {
      return SOUNDED.contains(var0) && AetherhavenWalkPlugin.config().dialogueSounds ? (Integer)SOUND_IDX.computeIfAbsent(var0, (var0x) -> {
         try {
            int var1 = SoundEvent.getAssetMap().getIndexOrDefault("AetherWalk_Emote_" + var0x, -1);
            if (var1 < 0) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] emote sound AetherWalk_Emote_" + var0x + " is missing");
            }

            return var1;
         } catch (Throwable var2) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] emote sound " + var0x + ": " + String.valueOf(var2));
            return -1;
         }
      }) : -1;
   }

   static String testEmotes(PlayerRef var0, World var1) {
      Talk var2 = (Talk)BY_PLAYER.get(var0.getUuid());
      double var3;
      double var5;
      double var7;
      String var9;
      if (var2 != null && var2.npc != null) {
         var3 = var2.nx;
         var5 = var2.ny + (double)var2.npcEye;
         var7 = var2.nz;
         var9 = "over the villager you are talking to";
      } else {
         Transform var10 = var0.getTransform();
         Vector3d var11 = var10.getPosition();
         double var12 = (double)var10.getRotation().yaw();
         var3 = var11.x - Math.sin(var12) * (double)2.5F;
         var7 = var11.z - Math.cos(var12) * (double)2.5F;
         var5 = var11.y + 1.6;
         var9 = "2.5 blocks in front of you";
      }

      for(int var16 = 0; var16 < ALL.length; ++var16) {
         String var17 = ALL[var16];
         double var18 = "Sigh".equals(var17) ? -0.34 : ("Heart".equals(var17) ? -0.3 : 0.31);
         double var14 = "Sigh".equals(var17) ? -0.14 : ("Heart".equals(var17) ? 0.42 : 0.4);
         HytaleServer.get().getTaskScheduler().schedule(() -> var1.execute(() -> {
               int var12 = spawnAt(var1, var17, var3, var5, var7, var18, var14);
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] test emote " + var17 + " sent to " + var12 + " player(s)");
            }), 2500L * (long)var16, TimeUnit.MILLISECONDS);
      }

      return var9;
   }

   static void quiet(UUID var0, long var1) {
      QUIET.put(var0, System.currentTimeMillis() + var1);
   }

   static boolean mutedVillagerVoice(PlayerRef var0, PlaySoundEvent2D var1) {
      try {
         Talk var2 = (Talk)BY_PLAYER.get(var0.getUuid());
         Long var3 = (Long)QUIET.get(var0.getUuid());
         boolean var4 = var3 != null && System.currentTimeMillis() < var3;
         if (!var4 && (var2 == null || !var2.neighbour) && !NeighbourTalk.justOpened(var0.getUuid())) {
            return false;
         } else {
            SoundEvent var5 = (SoundEvent)SoundEvent.getAssetMap().getAsset(var1.soundEventIndex);
            return var5 != null && var5.getId() != null && var5.getId().startsWith("Aetherhaven_Life_");
         }
      } catch (Throwable var6) {
         return false;
      }
   }

   static boolean onOutbound(PlayerRef var0, Packet var1) {
      if (var1 instanceof PlaySoundEvent2D var2) {
         if (mutedVillagerVoice(var0, var2)) {
            return true;
         }
      }

      boolean var10 = var1 instanceof Notification || var1 instanceof ShowEventTitle || var1 instanceof ServerMessage;
      if (var10 && !Switches.diamond(var0)) {
         return false;
      } else if (!(var1 instanceof Notification)) {
         if (var1 instanceof ShowEventTitle) {
            ShowEventTitle var13 = (ShowEventTitle)var1;
            return rewardTitle(var0, var13);
         } else if (var1 instanceof ServerMessage) {
            ServerMessage var12 = (ServerMessage)var1;
            return rewardChat(var0, var12);
         } else {
            if (var1 instanceof SpawnParticleSystem) {
               SpawnParticleSystem var11 = (SpawnParticleSystem)var1;
               if (var11.particleSystemId != null && var11.position != null) {
                  if (var11.particleSystemId.startsWith("Aetherhaven_Emotion_") && !BY_NPC.isEmpty()) {
                     if (AetherhavenWalkPlugin.config().dialogueEmotes && Switches.npcs()) {
                        for(Talk var5 : BY_NPC.values()) {
                           double var6 = var11.position.x - var5.nx;
                           double var8 = var11.position.z - var5.nz;
                           if (var6 * var6 + var8 * var8 < (double)6.25F && Math.abs(var11.position.y - var5.ny) < (double)4.0F) {
                              return true;
                           }
                        }

                        return false;
                     }

                     return false;
                  }

                  return false;
               }
            }

            return false;
         }
      } else {
         Notification var3 = (Notification)var1;
         return reputationNote(var0, var3) || itemNote(var0, var3);
      }
   }

   private static boolean reputationNote(PlayerRef var0, Notification var1) {
      try {
         if (AetherhavenWalkPlugin.config().dialogueHeartPop && var1.message != null && var1.message.messageId != null) {
            String var2 = var1.message.messageId;
            boolean var3 = var2.endsWith("reputation.dailyTalkGain");
            boolean var4 = var2.endsWith("reputation.giftRepChange");
            if (!var3 && !var4) {
               return false;
            } else {
               int var5 = 0;
               if (var1.message.params != null) {
                  Object var7 = var1.message.params.get("amount");
                  if (var7 instanceof IntParamValue) {
                     IntParamValue var6 = (IntParamValue)var7;
                     var5 = var6.value;
                  }
               }

               if (HELD_BYPASS.remove(var0.getUuid())) {
                  return false;
               } else {
                  DialogueStyle.Rows var10 = DialogueStyle.rows(var0.getUuid());
                  PageManager var11 = DialogueStyle.pageManager(var0.getUuid());
                  if (var10 != null && !"classic".equals(var10.style) && var11 != null && DialogueStyle.isDialogue(var11.getCustomPage())) {
                     var10.popAt = System.currentTimeMillis();
                     DialogueStyle.Rows var8 = DialogueStyle.rows(var0.getUuid());
                     DialogueFx.play(var0, var11, var5, var4 ? DialogueFx.tierFor(var5) : null, var8 == null ? -1 : var8.lastRep);
                     return true;
                  } else if (var3 && "cinematic".equals(DialogueStyle.style(var0.getUuid()))) {
                     holdPop(var0, var1, var5, 0);
                     return true;
                  } else {
                     return false;
                  }
               }
            }
         } else {
            return false;
         }
      } catch (Throwable var9) {
         return false;
      }
   }

   private static void holdPop(PlayerRef var0, Notification var1, int var2, int var3) {
      HytaleServer.get().getTaskScheduler().schedule(() -> {
         try {
            World var4 = Universe.get().getWorld(var0.getWorldUuid());
            if (var4 == null) {
               return;
            }

            var4.execute(() -> {
               try {
                  var var4x = var0.getReference();
                  if (var4x == null || !var4x.isValid()) {
                     return;
                  }

                  Player var5 = (Player)var4x.getStore().getComponent(var4x, Player.getComponentType());
                  if (var5 == null) {
                     return;
                  }

                  PageManager var6 = var5.getPageManager();
                  DialogueStyle.Rows var7 = DialogueStyle.rows(var0.getUuid());
                  if (var7 != null && !"classic".equals(var7.style) && var6 != null && DialogueStyle.isDialogue(var6.getCustomPage())) {
                     var7.popAt = System.currentTimeMillis();
                     int var8 = var7.lastRep >= 0 ? Math.max(0, var7.lastRep - var2) : -1;
                     DialogueFx.play(var0, var6, var2, (DialogueFx.Gift)null, var8);
                  } else if (var3 < 30) {
                     holdPop(var0, var1, var2, var3 + 1);
                  } else {
                     HELD_BYPASS.add(var0.getUuid());
                     var0.getPacketHandler().writeNoCache(var1);
                  }
               } catch (Throwable var9) {
               }

            });
         } catch (Throwable var5) {
         }

      }, 100L, TimeUnit.MILLISECONDS);
   }

   private static PageManager cinematicTalk(PlayerRef var0) {
      DialogueStyle.Rows var1 = DialogueStyle.rows(var0.getUuid());
      PageManager var2 = DialogueStyle.pageManager(var0.getUuid());
      return var1 != null && !"classic".equals(var1.style) && var2 != null && DialogueStyle.isDialogue(var2.getCustomPage()) ? var2 : null;
   }

   private static String param(FormattedMessage var0, String var1) {
      if (var0 != null && var0.params != null) {
         Object var2 = var0.params.get(var1);
         if (var2 instanceof StringParamValue) {
            StringParamValue var5 = (StringParamValue)var2;
            return var5.value;
         } else if (var2 instanceof IntParamValue) {
            IntParamValue var4 = (IntParamValue)var2;
            return String.valueOf(var4.value);
         } else if (var2 instanceof LongParamValue) {
            LongParamValue var3 = (LongParamValue)var2;
            return String.valueOf(var3.value);
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private static boolean itemNote(PlayerRef var0, Notification var1) {
      try {
         if (AetherhavenWalkPlugin.config().dialogueGiftBanner && var1.item != null && var1.item.itemId != null) {
            PageManager var2 = cinematicTalk(var0);
            if (var2 == null) {
               return false;
            } else {
               DialogueFx.banner(var0, var2, var1.item.itemId, (String)null, var1.item.quantity, "You received");
               return true;
            }
         } else {
            return false;
         }
      } catch (Throwable var3) {
         return false;
      }
   }

   private static boolean rewardTitle(PlayerRef var0, ShowEventTitle var1) {
      try {
         if (AetherhavenWalkPlugin.config().dialogueGiftBanner && var1.primaryTitle != null && var1.primaryTitle.messageId != null) {
            if (!var1.primaryTitle.messageId.endsWith("banner.reputation.unlock.primary")) {
               return false;
            } else {
               PageManager var2 = cinematicTalk(var0);
               if (var2 == null) {
                  return false;
               } else {
                  FormattedMessage var3 = var1.secondaryTitle;
                  String var4 = param(var3, "item");
                  int var5 = 0;

                  try {
                     String var6 = param(var3, "count");
                     if (var6 != null) {
                        var5 = Integer.parseInt(var6.trim());
                     }
                  } catch (NumberFormatException var8) {
                  }

                  boolean var10 = var3 != null && var3.messageId != null && var3.messageId.endsWith(".recipe");
                  String var7 = DialogueWords.itemIdForName(var4);
                  DialogueFx.banner(var0, var2, var10 ? null : var7, var4, var5, var10 ? "New recipe" : "You received");
                  return true;
               }
            }
         } else {
            return false;
         }
      } catch (Throwable var9) {
         return false;
      }
   }

   private static boolean rewardChat(PlayerRef var0, ServerMessage var1) {
      try {
         if (AetherhavenWalkPlugin.config().dialogueGiftBanner && var1.message != null && var1.message.messageId != null) {
            String var2 = var1.message.messageId.toLowerCase(Locale.ROOT);
            if (var2.startsWith("aetherhaven") && !var2.contains(".fail") && !var2.contains("error") && !var2.contains("limit")) {
               if (!var2.contains("received") && !var2.contains("reward") && !var2.contains("token") && !var2.contains("blueprint") && !var2.contains("unlock")) {
                  return false;
               } else {
                  PageManager var3 = cinematicTalk(var0);
                  if (var3 == null) {
                     return false;
                  } else {
                     String var4 = param(var1.message, "item");
                     if (var4 != null) {
                        DialogueFx.banner(var0, var3, DialogueWords.itemIdForName(var4), var4, 0, "You received");
                     }

                     return true;
                  }
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } catch (Throwable var5) {
         return false;
      }
   }

   static boolean giftMoment(String var0) {
      if (var0 == null) {
         return false;
      } else {
         String var1 = var0.toLowerCase(Locale.ROOT);
         return var1.startsWith("gift_") && !var1.startsWith("gift_confirm") || var1.startsWith("rep_reward");
      }
   }

   private static void giftBanner(Talk var0, String var1) {
      if (var1 != null && var1.startsWith("gift_") && !var1.startsWith("gift_confirm")) {
         if (AetherhavenWalkPlugin.config().dialogueGiftBanner) {
            DialogueStyle.Rows var2 = DialogueStyle.rows(var0.player);
            if (var2 != null && !"classic".equals(var2.style)) {
               String var3 = var2.bannerItem;
               if (var3 != null && System.currentTimeMillis() - var2.bannerAt <= 8000L) {
                  var2.bannerItem = null;
                  DialogueFx.banner(var0.pr, DialogueStyle.pageManager(var0.player), var3);
               }
            }
         }
      }
   }

   static void loadMet(Path var0) {
      metFile = var0;

      try {
         if (Files.isRegularFile(var0, new LinkOption[0])) {
            InputStream var1 = Files.newInputStream(var0);

            try {
               MET.load(var1);
            } catch (Throwable var5) {
               if (var1 != null) {
                  try {
                     var1.close();
                  } catch (Throwable var4) {
                     var5.addSuppressed(var4);
                  }
               }

               throw var5;
            }

            if (var1 != null) {
               var1.close();
            }

            HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
            int var10001 = MET.size();
            var10000.log("[Aetherfolk] who met whom: " + var10001 + " entries read from " + String.valueOf(var0));
         } else {
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] who met whom: no file yet, it will be saved to " + String.valueOf(var0));
         }
      } catch (Throwable var6) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] could not read who met whom: " + String.valueOf(var6));
      }

   }

   private static boolean inList(String var0, String var1) {
      String var2 = MET.getProperty(var0, "");
      return !var2.isEmpty() && Set.of(var2.split(",")).contains(var1);
   }

   private static void addTo(String var0, String var1) {
      String var2 = MET.getProperty(var0, "");
      MET.setProperty(var0, var2.isEmpty() ? var1 : var2 + "," + var1);
   }

   private static void removeFrom(String var0, String var1) {
      StringBuilder var2 = new StringBuilder();

      for(String var6 : MET.getProperty(var0, "").split(",")) {
         if (!var6.isEmpty() && !var6.equals(var1)) {
            if (var2.length() > 0) {
               var2.append(',');
            }

            var2.append(var6);
         }
      }

      if (var2.length() == 0) {
         MET.remove(var0);
      } else {
         MET.setProperty(var0, var2.toString());
      }

   }

   private static void saveMet() {
      Properties var0 = (Properties)MET.clone();
      Path var1 = metFile;
      if (var1 != null) {
         HytaleServer.get().getTaskScheduler().execute(() -> {
            try {
               Files.createDirectories(var1.getParent());
               OutputStream var2 = Files.newOutputStream(var1);

               try {
                  var0.store(var2, "Aetherfolk: villagers each player has talked to (title cards). <player>.visitors = met while not living in town");
               } catch (Throwable var6) {
                  if (var2 != null) {
                     try {
                        var2.close();
                     } catch (Throwable var5) {
                        var6.addSuppressed(var5);
                     }
                  }

                  throw var6;
               }

               if (var2 != null) {
                  var2.close();
               }
            } catch (Throwable var7) {
               ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] could not save who met whom: " + String.valueOf(var7));
            }

         });
      }
   }

   static synchronized boolean hasMet(UUID var0, UUID var1) {
      return var0 != null && var1 != null && inList(var0.toString(), var1.toString());
   }

   private static synchronized int meeting(UUID var0, UUID var1, boolean var2) {
      String var3 = var0.toString();
      String var4 = var3 + ".visitors";
      String var5 = var1.toString();
      if (!inList(var3, var5)) {
         addTo(var3, var5);
         if (var2) {
            addTo(var4, var5);
         }

         saveMet();
         return 1;
      } else if (!var2 && inList(var4, var5)) {
         removeFrom(var4, var5);
         saveMet();
         return 2;
      } else {
         return 0;
      }
   }

   static synchronized int nameMeeting(UUID var0, String var1, boolean var2) {
      String var3 = String.valueOf(var0) + ".names";
      String var4 = String.valueOf(var0) + ".nameVisitors";
      String var5 = var1.trim().toLowerCase(Locale.ROOT).replace(",", " ");
      if (!inList(var3, var5)) {
         addTo(var3, var5);
         if (var2) {
            addTo(var4, var5);
         }

         saveMet();
         return 1;
      } else if (!var2 && inList(var4, var5)) {
         removeFrom(var4, var5);
         saveMet();
         return 2;
      } else {
         return 0;
      }
   }

   static boolean titleCardShowing(UUID var0) {
      Talk var1 = var0 == null ? null : (Talk)BY_PLAYER.get(var0);
      return var1 != null && var1.firstMeet && var1.confirmed && (!var1.meetChecked || DialogueFx.meetCardActive(var0));
   }

   private static void firstCheck(Talk var0, Store<EntityStore> var1) {
      var0.firstMeet = false;
      Config var2 = AetherhavenWalkPlugin.config();
      DialogueStyle.Rows var3 = DialogueStyle.rows(var0.player);
      String var4 = DialogueStyle.style(var0.player);
      if (var2.dialogueMeetCard && !"classic".equals(var4)) {
         try {
            UUIDComponent var5 = (UUIDComponent)var1.getComponent(var0.npc, UUIDComponent.getComponentType());
            String var6 = status(var0.npc, var1);
            boolean var7 = !"resident".equals(var6) && !"other".equals(var6);
            int var8 = var5 == null ? 0 : meeting(var0.player, var5.getUuid(), var7);
            if (var8 == 0) {
               var0.meetChecked = true;
               return;
            }

            var0.firstMeet = true;
            var0.visitor = var7;
            var0.movedIn = var8 == 2;
            var0.title = "adventurer".equals(var6) ? "Adventurer" : (var7 ? wanderTitle(var5.getUuid()) : null);
            String var9 = speakerName(var0);
            if (var9 != null) {
               int var10 = nameMeeting(var0.player, var9, var7);
               var0.nameDone = true;
               if (var10 == 0) {
                  var0.firstMeet = false;
                  var0.meetChecked = true;
                  return;
               }

               if (var10 == 2) {
                  var0.movedIn = true;
               }

               var0.confirmed = true;
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] title card: status=" + var6 + (var0.movedIn ? " (moved in since last time)" : " (first meeting)"));
               DialogueFx.hideTag(var0.pr, DialogueStyle.pageManager(var0.player));
            }
         } catch (Throwable var11) {
            var0.meetChecked = true;
            ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] first meeting: " + String.valueOf(var11));
         }

      } else {
         var0.meetChecked = true;
      }
   }

   private static String speakerName(Talk var0) {
      try {
         DialogueStyle.Rows var1 = DialogueStyle.rows(var0.player);
         if (var1 != null && var1.curSpeaker != null) {
            String var2 = var0.pr != null && var0.pr.getLanguage() != null ? var0.pr.getLanguage() : "en-US";
            String var3 = DialogueWords.plain(var1.curSpeaker, var2);
            return var3 != null && !var3.isBlank() ? var3 : null;
         } else {
            return null;
         }
      } catch (Throwable var4) {
         return null;
      }
   }

   private static void meet(Talk var0, DialoguePage var1, Store<EntityStore> var2) {
      DialogueStyle.Rows var3 = DialogueStyle.rows(var0.player);
      PageManager var4 = DialogueStyle.pageManager(var0.player);
      if (var3 != null && var3.curSpeaker != null) {
         var0.meetChecked = true;

         try {
            PlayerRef var5 = var0.pr;
            String var6 = var5 != null && var5.getLanguage() != null ? var5.getLanguage() : "en-US";
            String var7 = DialogueWords.plain(var3.curSpeaker, var6);
            if (var7 == null || var7.isBlank()) {
               var0.firstMeet = false;
               if (var0.confirmed) {
                  DialogueFx.showTag(var5, var4);
               }

               return;
            }

            if (!var0.nameDone) {
               var0.nameDone = true;
               int var8 = nameMeeting(var0.player, var7, var0.visitor);
               if (var8 == 0) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] no title card for " + var7 + ": you have met them before (remembered by name)");
                  var0.firstMeet = false;
                  return;
               }

               if (var8 == 2) {
                  var0.movedIn = true;
               }

               var0.confirmed = true;
               DialogueFx.hideTag(var5, var4);
            }

            String var10 = var0.title != null ? var0.title : job(var0, var1, var2, var6);
            if (var0.movedIn && var10 == null) {
               var10 = "Townsfolk";
            }

            if (var10 != null && var10.equalsIgnoreCase(var7)) {
               var10 = null;
            }

            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] first meeting: " + var7 + (var10 == null ? " (no job found)" : ", " + var10));
            DialogueFx.meet(var5, var4, var7, var10);
         } catch (Throwable var9) {
            ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] first meeting: " + String.valueOf(var9));
            if (var0.confirmed) {
               DialogueFx.showTag(var0.pr, var4);
            }
         }

      } else {
         if (System.currentTimeMillis() - var0.startedAt > 3000L) {
            var0.meetChecked = true;
            var0.firstMeet = false;
            if (var0.confirmed) {
               DialogueFx.showTag(var0.pr, var4);
            }
         }

      }
   }

   private static String translate(String var0, String var1) {
      if (var0 != null && !var0.isBlank()) {
         try {
            String var2 = DialogueMessagePlainText.resolve(Message.translation(var0), var1);
            return var2 != null && !var2.isBlank() && !var2.equals(var0) ? var2.trim() : null;
         } catch (Throwable var3) {
            return null;
         }
      } else {
         return null;
      }
   }

   static String whoIs(Ref<EntityStore> var0, Store<EntityStore> var1) {
      try {
         TownVillagerBinding var2 = (TownVillagerBinding)var1.getComponent(var0, TownVillagerBinding.getComponentType());
         TownsfolkCharacterBinding var3 = (TownsfolkCharacterBinding)var1.getComponent(var0, TownsfolkCharacterBinding.getComponentType());
         TownsfolkProgress var4 = var2 != null && var3 != null ? DialogueJob.progressOf(var1, var2, var3) : null;
         String var10000 = var2 == null ? "-" : var2.getKind();
         return "kind " + var10000 + ", assignment " + (var3 == null ? "-" : var3.getAssignmentKind()) + ", character " + (var3 == null ? "-" : var3.getCharacterId()) + ", town record " + (var4 != null) + ", works " + DialogueJob.worker(var4) + ", status " + status(var0, var1);
      } catch (Throwable var5) {
         return "? " + String.valueOf(var5);
      }
   }

   static boolean townWorker(Ref<EntityStore> var0, Store<EntityStore> var1) {
      try {
         TownVillagerBinding var2 = (TownVillagerBinding)var1.getComponent(var0, TownVillagerBinding.getComponentType());
         TownsfolkCharacterBinding var3 = (TownsfolkCharacterBinding)var1.getComponent(var0, TownsfolkCharacterBinding.getComponentType());
         return var2 != null && var3 != null && DialogueJob.worker(DialogueJob.progressOf(var1, var2, var3));
      } catch (Throwable var4) {
         return false;
      }
   }

   static boolean residentTownsfolk(Ref<EntityStore> var0, Store<EntityStore> var1) {
      try {
         TownVillagerBinding var2 = (TownVillagerBinding)var1.getComponent(var0, TownVillagerBinding.getComponentType());
         TownsfolkCharacterBinding var3 = (TownsfolkCharacterBinding)var1.getComponent(var0, TownsfolkCharacterBinding.getComponentType());
         if (var2 != null && var3 != null && var2.getTownId() != null && var3.getCharacterId() != null) {
            World var4 = ((EntityStore)var1.getExternalData()).getWorld();
            TownManager var5 = var4 == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(var4, AetherhavenPlugin.get());
            TownRecord var6 = var5 == null ? null : var5.getTown(var2.getTownId());
            return var6 != null && var6.getTownsfolkProgress().get(DialogueJob.progressKey(var3.getCharacterId())) != null;
         } else {
            return false;
         }
      } catch (Throwable var7) {
         return false;
      }
   }

   static String titleFor(Ref<EntityStore> var0, Store<EntityStore> var1) {
      String var2 = status(var0, var1);
      if ("adventurer".equals(var2)) {
         return "Adventurer";
      } else if (!"resident".equals(var2) && !"other".equals(var2)) {
         UUIDComponent var3 = (UUIDComponent)var1.getComponent(var0, UUIDComponent.getComponentType());
         return var3 == null ? null : wanderTitle(var3.getUuid());
      } else {
         return null;
      }
   }

   static String wanderTitle(UUID var0) {
      return WANDER[Math.floorMod(var0.hashCode(), WANDER.length)];
   }

   static String status(Ref<EntityStore> var0, Store<EntityStore> var1) {
      String var2 = null;
      String var3 = null;

      try {
         TownVillagerBinding var4 = (TownVillagerBinding)var1.getComponent(var0, TownVillagerBinding.getComponentType());
         if (var4 != null) {
            var2 = var4.getKind();
         }
      } catch (Throwable var6) {
      }

      try {
         TownsfolkCharacterBinding var7 = (TownsfolkCharacterBinding)var1.getComponent(var0, TownsfolkCharacterBinding.getComponentType());
         if (var7 != null) {
            var3 = var7.getAssignmentKind();
         }
      } catch (Throwable var5) {
      }

      if (var3 != null && var3.equalsIgnoreCase("guild_adventurer")) {
         return "adventurer";
      } else if (townWorker(var0, var1)) {
         return "resident";
      } else if (var3 != null && var3.equalsIgnoreCase("tourist")) {
         return "visitor";
      } else if (var2 == null || var2.isBlank() || !TownVillagerBinding.isVisitorKind(var2) && !TownVillagerBinding.isRescueKind(var2)) {
         if (residentTownsfolk(var0, var1)) {
            return "resident";
         } else if (var2 != null && !var2.isBlank()) {
            return "resident";
         } else {
            return var3 != null ? "visitor" : "other";
         }
      } else {
         return "visitor";
      }
   }

   private static String job(Talk var0, DialoguePage var1, Store<EntityStore> var2, String var3) {
      String var4 = null;
      String var5 = null;

      try {
         TownVillagerBinding var6 = (TownVillagerBinding)var2.getComponent(var0.npc, TownVillagerBinding.getComponentType());
         if (var6 != null) {
            var4 = var6.getKind();
         }
      } catch (Throwable var16) {
      }

      try {
         if (var4 == null || var4.isBlank()) {
            TownsfolkCharacterBinding var18 = (TownsfolkCharacterBinding)var2.getComponent(var0.npc, TownsfolkCharacterBinding.getComponentType());
            if (var18 != null) {
               var4 = var18.getAssignmentKind();
            }
         }
      } catch (Throwable var17) {
      }

      try {
         NPCComponent var19 = (NPCComponent)var2.getComponent(var0.npc, NPCComponent.getComponentType());
         if (var19 != null) {
            var5 = var19.getRoleName();
         }
      } catch (Throwable var15) {
      }

      String var20 = null;

      try {
         var20 = translate(AetherhavenRoleLabels.professionTranslationKey(var4 == null ? "" : var4, var5 == null ? "" : var5), var3);
      } catch (Throwable var14) {
      }

      if (var20 == null && var4 != null && !var4.isBlank()) {
         try {
            var20 = AetherhavenRoleLabels.kindDisplayTitle(var4);
         } catch (Throwable var13) {
         }
      }

      if (var20 == null) {
         Object var7 = get(fTree, var1);
         Object var8 = get(fNode, var1);
         if (var7 instanceof DialogueTreeDefinition) {
            DialogueTreeDefinition var9 = (DialogueTreeDefinition)var7;
            if (var8 instanceof String) {
               String var10 = (String)var8;
               DialogueNodeDefinition var11 = var9.getNode(var10);
               String var12 = var11 == null ? null : var11.getSpeaker();
               if (var12 != null && var12.endsWith(".speaker")) {
                  var20 = translate(var12.substring(0, var12.length() - ".speaker".length()) + ".profession", var3);
               }
            }
         }
      }

      if (var20 != null && (var20.equalsIgnoreCase("resident") || var20.isBlank())) {
         var20 = null;
      }

      ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] job lookup: kind=" + var4 + " role=" + var5 + " -> " + var20);
      return var20;
   }

   static final class Talk {
      final UUID player;
      volatile PlayerRef pr;
      volatile Ref<EntityStore> npc;
      volatile double px;
      volatile double py;
      volatile double pz;
      volatile double nx;
      volatile double ny;
      volatile double nz;
      volatile float npcEye = 1.6F;
      volatile boolean newLine;
      volatile boolean neighbour;
      volatile long startedAt;
      volatile boolean meetChecked;
      volatile boolean firstMeet;
      volatile boolean movedIn;
      volatile boolean visitor;
      volatile boolean nameDone;
      volatile boolean confirmed;
      volatile String title;
      volatile long seen;
      String lastNode;
      long lastEmoteAt;
      volatile long glanceFrom;
      volatile long glanceUntil;
      volatile double glanceSign = (double)1.0F;
      String lastEmoteName;
      long lastEmoteNameAt;
      volatile DialogueJob.Info job;
      boolean jobPushed;

      Talk(UUID var1) {
         this.player = var1;
      }
   }
}
