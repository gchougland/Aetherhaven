package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class KweebecVoice {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String YOUNG = "KweebecYoung";
   static final String GUARD = "KweebecGuard";
   static final String ELDER = "KweebecElder";
   static final String VULPIN_F = "VulpinFemale";
   static final String VULPIN_M = "VulpinMale";
   private static final String VULPIN_KIND = "Vulpin";
   static final String EVENT_PREFIX = "AetherWalk_Voice_";
   static final Map<String, Integer> COUNTS = Map.ofEntries(Map.entry("Talk", 3), Map.entry("Question", 2), Map.entry("Laugh", 2), Map.entry("Gasp", 2), Map.entry("Grumble", 2), Map.entry("Groan", 2), Map.entry("Yawn", 2), Map.entry("Sigh", 2), Map.entry("Stomach", 1), Map.entry("Idle", 4), Map.entry("Work", 4), Map.entry("Thinking", 2));
   static final String[] VOICES = new String[]{"KweebecYoung", "KweebecGuard", "KweebecElder", "VulpinFemale", "VulpinMale"};
   private static final Random RND = new Random();
   private static final Map<String, String> BY_ROLE = new ConcurrentHashMap<>();
   private static final Map<String, Integer> EVENT_INDEX = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, String> LAST_CLIP = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, Long> HURT_UNTIL = new ConcurrentHashMap<>();
   private static final Properties LENGTHS = new Properties();
   private static boolean started;
   private static volatile long lastAnyAt;

   private KweebecVoice() {
   }

   static String voiceForRole(String var0, String var1, String var2, String var3) {
      return voiceForRole(var0, var1, var2, var3, false);
   }

   static String voiceForRole(String var0, String var1, String var2, String var3, boolean var4) {
      if (var0 == null) {
         return null;
      } else {
         String var5 = var0.toLowerCase(Locale.ROOT);
         if (!var5.startsWith("aetherhaven") && (var4 || NeighbourTalk.containsAny(var5, NeighbourTalk.split(var1)))) {
            if (NeighbourTalk.containsAny(var5, NeighbourTalk.split(var2))) {
               return "KweebecGuard";
            } else {
               return NeighbourTalk.containsAny(var5, NeighbourTalk.split(var3)) ? "KweebecYoung" : "KweebecElder";
            }
         } else {
            return null;
         }
      }
   }

   static boolean isVulpinRole(String var0, boolean var1) {
      if (var0 == null) {
         return false;
      } else {
         String var2 = var0.toLowerCase(Locale.ROOT);
         if (var2.startsWith("aetherhaven")) {
            return false;
         } else {
            return var1 || var2.contains("vulpin") || var2.contains("feran");
         }
      }
   }

   static String vulpinVoiceFor(String var0, UUID var1) {
      String var2 = var0 == null ? "" : var0.toLowerCase(Locale.ROOT);
      if (var2.contains("female")) {
         return "VulpinFemale";
      } else if (var2.contains("male")) {
         return "VulpinMale";
      } else {
         return var2.contains("vulpin") ? "VulpinFemale" : "VulpinMale";
      }
   }

   private static String concrete(String var0, String var1, Ref<EntityStore> var2, Store<EntityStore> var3) {
      if (!"Vulpin".equals(var0)) {
         return var0;
      } else {
         UUID var4 = null;

         try {
            UUIDComponent var5 = (UUIDComponent)var3.getComponent(var2, UUIDComponent.getComponentType());
            var4 = var5 == null ? null : var5.getUuid();
         } catch (Throwable var6) {
         }

         return vulpinVoiceFor(var1, var4);
      }
   }

   static String voiceOf(Ref<EntityStore> var0, Store<EntityStore> var1) {
      Config var2 = AetherhavenWalkPlugin.config();
      if (var2.kweebecVoice && Switches.npcs() && var0 != null && var0.isValid()) {
         NPCComponent var3 = (NPCComponent)var1.getComponent(var0, NPCComponent.getComponentType());
         String var4 = var3 == null ? null : var3.getRoleName();
         if (var4 != null && !var4.isBlank()) {
            String var5 = (String)BY_ROLE.get(var4);
            if (var5 != null) {
               return var5.isEmpty() ? null : concrete(var5, var4, var0, var1);
            } else {
               String var6 = TalkMouth.rigOf(var0, var1);
               boolean var7 = "Kweebec".equals(var6);
               String var8 = voiceForRole(var4.trim(), var2.kweebecVoiceRoles, var2.kweebecVoiceGuards, var2.kweebecVoiceYoung, var7);
               if (var8 == null && isVulpinRole(var4.trim(), "Feran".equals(var6))) {
                  var8 = "Vulpin";
               }

               if (var8 == null) {
                  BY_ROLE.put(var4, "");
                  return null;
               } else {
                  NeighbourTalk.RoleInfo var9 = NeighbourTalk.infoFor(var0, var1);
                  if (var9 == null) {
                     return null;
                  } else if (var9.eligible && !NeighbourTalk.isAetherhavenOwn(var0, var1)) {
                     BY_ROLE.put(var4, var8);
                     ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] kweebec voice: role " + var4 + " -> " + ("Vulpin".equals(var8) ? (var4.toLowerCase(Locale.ROOT).contains("vulpin") ? "the female Vulpin voice" : "the male Vulpin voice (Feran)") : var8) + (var7 ? " (Kweebec model)" : ""));
                     return concrete(var8, var4, var0, var1);
                  } else {
                     BY_ROLE.put(var4, "");
                     return null;
                  }
               }
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static boolean takesOver(Ref<EntityStore> var0, Store<EntityStore> var1) {
      return voiceOf(var0, var1) != null;
   }

   static String categoryForLine(String var0, String var1, String var2, Random var3) {
      String var4 = var2 == null ? "" : var2.strip();
      switch (var1 == null ? "" : var1.trim().toLowerCase(Locale.ROOT)) {
         case "question":
            return "Question";
         case "laugh":
            return "Laugh";
         case "gasp":
         case "surprise":
            return "Gasp";
         case "grumble":
            return "Grumble";
         case "groan":
            return "Groan";
         case "sigh":
         case "bored":
            return "Sigh";
         default:
            if (var4.endsWith("?")) {
               return "Question";
            } else {
               String var6 = var0 == null ? "" : var0.toLowerCase(Locale.ROOT);
               int var7 = var6.lastIndexOf("__");
               switch (var7 < 0 ? "" : var6.substring(var7 + 2)) {
                  case "sigh" -> {
                     return "Sigh";
                  }
                  case "angry" -> {
                     return "Grumble";
                  }
                  case "gloom" -> {
                     return "Groan";
                  }
                  case "surprise" -> {
                     return "Gasp";
                  }
                  case "star" -> {
                     return var3.nextDouble() < 0.3 ? "Laugh" : "Talk";
                  }
                  default -> {
                     return TalkLife.thinkingLine(var1, var2) ? "Thinking" : "Talk";
                  }
               }
            }
      }
   }

   static String clipName(String var0, String var1, int var2) {
      return var0 + "_" + var1 + "_" + var2;
   }

   static int pickClip(String var0, String var1, int var2, Random var3) {
      int var4 = (Integer)COUNTS.getOrDefault(var1, 1);
      if (var4 <= 1) {
         return 1;
      } else {
         int var5 = 1 + var3.nextInt(var4);
         if (var5 == var2) {
            var5 = 1 + var5 % var4;
         }

         return var5;
      }
   }

   static long lengthMs(String var0) {
      try {
         return Long.parseLong(LENGTHS.getProperty(var0, "2000"));
      } catch (NumberFormatException var2) {
         return 2000L;
      }
   }

   private static int eventIndex(String var0) {
      return (Integer)EVENT_INDEX.computeIfAbsent(var0, (var0x) -> {
         try {
            int var1 = SoundEvent.getAssetMap().getIndexOrDefault("AetherWalk_Voice_" + var0x, -1);
            if (var1 < 0) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] kweebec voice: sound event AetherWalk_Voice_" + var0x + " is missing");
            }

            return var1;
         } catch (Throwable var2) {
            return -1;
         }
      });
   }

   static long play(Ref<EntityStore> var0, Store<EntityStore> var1, String var2, String var3) {
      Config var4 = AetherhavenWalkPlugin.config();
      if (var2 == null) {
         return 0L;
      } else {
         try {
            TransformComponent var5 = (TransformComponent)var1.getComponent(var0, TransformComponent.getComponentType());
            if (var5 == null) {
               return 0L;
            } else {
               Vector3d var6 = var5.getPosition();
               double var7 = 1.2;
               ModelComponent var9 = (ModelComponent)var1.getComponent(var0, ModelComponent.getComponentType());
               if (var9 != null && var9.getModel() != null) {
                  var7 = (double)var9.getModel().getEyeHeight();
               }

               String var10 = (String)LAST_CLIP.get(var0);
               int var11 = 0;
               if (var10 != null && var10.startsWith(var3 + "_")) {
                  try {
                     var11 = Integer.parseInt(var10.substring(var3.length() + 1));
                  } catch (NumberFormatException var26) {
                  }
               }

               int var12 = pickClip(var2, var3, var11, RND);
               LAST_CLIP.put(var0, var3 + "_" + var12);
               String var13 = clipName(var2, var3, var12);
               int var14 = eventIndex(var13);
               if (var14 < 0) {
                  return 0L;
               } else {
                  World var15 = ((EntityStore)var1.getExternalData()).getWorld();
                  double var16 = Math.max((double)8.0F, var4.kweebecVoiceRange);

                  for(PlayerRef var19 : var15.getPlayerRefs()) {
                     try {
                        if (var19 != null && var19.getTransform() != null) {
                           Vector3d var20 = var19.getTransform().getPosition();
                           double var21 = var6.x - var20.x;
                           double var23 = var6.z - var20.z;
                           if (!(var21 * var21 + var23 * var23 > var16 * var16)) {
                              var19.getPacketHandler().writeNoCache(new PlaySoundEvent3D(var14, SoundCategory.SFX, (Integer)null, new Position(var6.x, var6.y + var7 * 0.9, var6.z), 1.0F, 1.0F));
                           }
                        }
                     } catch (Throwable var25) {
                        ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] kweebec voice to one player: " + String.valueOf(var25));
                     }
                  }

                  lastAnyAt = System.currentTimeMillis();
                  return lengthMs(var13);
               }
            }
         } catch (Throwable var27) {
            ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] kweebec voice: " + String.valueOf(var27));
            return 0L;
         }
      }
   }

   static void line(Ref<EntityStore> var0, String var1, String var2, String var3, Store<EntityStore> var4) {
      String var5 = voiceOf(var0, var4);
      if (var5 != null) {
         String var6 = categoryForLine(var1, var2, var3, RND);
         play(var0, var4, var5, var6);
      }
   }

   static synchronized void start(Config var0) {
      if (!started && var0 != null) {
         started = true;

         try {
            EntityStore.REGISTRY.registerSystem(new Tick());
            EntityStore.REGISTRY.registerSystem(new Hurt());
         } catch (Throwable var2) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] kweebec voices could not register their systems: " + String.valueOf(var2));
         }

      }
   }

   static String everydayCategory(boolean var0, double var1) {
      double[] var3 = var0 ? new double[]{0.34, 0.3, 0.1, 0.1, 0.1, 0.06, (double)0.0F} : new double[]{0.04, (double)0.5F, 0.05, 0.12, 0.08, 0.21, (double)0.0F};
      String[] var4 = new String[]{"Yawn", "Idle", "Sigh", "Thinking", "Stomach", "Work"};
      double var5 = (double)0.0F;

      for(int var7 = 0; var7 < var4.length; ++var7) {
         var5 += var3[var7];
         if (var1 < var5) {
            return var4[var7];
         }
      }

      return "Idle";
   }

   static {
      try {
         InputStream var0 = KweebecVoice.class.getResourceAsStream("/kweebec_voice_ms.properties");

         try {
            if (var0 != null) {
               LENGTHS.load(var0);
            }
         } catch (Throwable var4) {
            if (var0 != null) {
               try {
                  var0.close();
               } catch (Throwable var3) {
                  var4.addSuppressed(var3);
               }
            }

            throw var4;
         }

         if (var0 != null) {
            var0.close();
         }
      } catch (Throwable var5) {
      }

   }

   static final class Tick extends EntityTickingSystem<EntityStore> {
      private final Map<Ref<EntityStore>, Long> due = new ConcurrentHashMap<>();
      private int sweep;
      private boolean warned;

      @Nonnull
      public Query<EntityStore> getQuery() {
         return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
      }

      public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
         Config var6 = AetherhavenWalkPlugin.config();
         if (var6.kweebecVoice && var6.kweebecVoiceAmbient && Switches.npcs()) {
            try {
               NPCComponent var7 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
               String var8 = var7 == null ? null : var7.getRoleName();
               if (var8 == null) {
                  return;
               }

               String var9 = (String)KweebecVoice.BY_ROLE.get(var8);
               if (var9 != null && var9.isEmpty()) {
                  return;
               }

               var var10 = var3.getReferenceTo(var2);
               long var11 = System.currentTimeMillis();
               Long var13 = (Long)this.due.get(var10);
               if (var13 != null && var11 < var13) {
                  return;
               }

               if ((++this.sweep & 2047) == 0) {
                  this.due.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                  KweebecVoice.LAST_CLIP.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
                  KweebecVoice.HURT_UNTIL.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
               }

               String var14 = KweebecVoice.voiceOf(var10, var4);
               if (var14 == null) {
                  return;
               }

               if (var13 == null) {
                  this.due.put(var10, var11 + 2000L + (long)KweebecVoice.RND.nextInt((int)Math.max((double)1000.0F, var6.kweebecVoiceMinSeconds * (double)1000.0F)));
                  return;
               }

               long var15 = (long)(var6.kweebecVoiceMinSeconds * (double)1000.0F + KweebecVoice.RND.nextDouble() * Math.max((double)0.0F, var6.kweebecVoiceMaxSeconds - var6.kweebecVoiceMinSeconds) * (double)1000.0F);
               TransformComponent var17 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
               if (var17 == null || !playerNear(var4, var17.getPosition(), var6.kweebecVoiceRange) || TalkLife.BY_NPC.containsKey(var10) || var11 - KweebecVoice.lastAnyAt < 700L) {
                  this.due.put(var10, var11 + 4000L + (long)KweebecVoice.RND.nextInt(6000));
                  return;
               }

               boolean var18 = Ambience.isNight(dayProgress(var4));
               String var19 = KweebecVoice.everydayCategory(var18, KweebecVoice.RND.nextDouble());
               long var20 = KweebecVoice.play(var10, var4, var14, var19);
               this.due.put(var10, var11 + Math.max(var20, 1500L) + var15);
            } catch (Throwable var22) {
               if (!this.warned) {
                  this.warned = true;
                  ((HytaleLogger.Api)KweebecVoice.LOG.atWarning()).log("[Aetherfolk] kweebec voice problem (first occurrence shown; the NPCs carry on): " + String.valueOf(var22));
               }
            }

         }
      }

      private static boolean playerNear(Store<EntityStore> var0, Vector3d var1, double var2) {
         SpatialResource<Ref<EntityStore>, EntityStore> var4 = var0.getResource(EntityModule.get().getPlayerSpatialResourceType());
         if (var4 == null) {
            return false;
         } else {
            List<Ref<EntityStore>> var5 = SpatialResource.getThreadLocalReferenceList();
            var4.getSpatialStructure().collect(var1, Math.max((double)8.0F, var2), var5);
            return !var5.isEmpty();
         }
      }

      private static float dayProgress(Store<EntityStore> var0) {
         try {
            WorldTimeResource var1 = (WorldTimeResource)var0.getResource(WorldTimeResource.getResourceType());
            return var1 == null ? 0.5F : var1.getDayProgress();
         } catch (Throwable var2) {
            return 0.5F;
         }
      }
   }

   static final class Hurt extends DamageEventSystem {
      @Nonnull
      public Query<EntityStore> getQuery() {
         return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
      }

      public SystemGroup<EntityStore> getGroup() {
         return DamageModule.get().getInspectDamageGroup();
      }

      public void handle(int var1, @Nonnull ArchetypeChunk<EntityStore> var2, @Nonnull Store<EntityStore> var3, @Nonnull CommandBuffer<EntityStore> var4, @Nonnull Damage var5) {
         Config var6 = AetherhavenWalkPlugin.config();
         if (var6.kweebecVoice && Switches.npcs() && !var5.isCancelled() && !(var5.getAmount() <= 0.0F)) {
            try {
               var var7 = var2.getReferenceTo(var1);
               long var8 = System.currentTimeMillis();
               Long var10 = (Long)KweebecVoice.HURT_UNTIL.get(var7);
               if (var10 != null && var8 < var10) {
                  return;
               }

               String var11 = KweebecVoice.voiceOf(var7, var3);
               if (var11 == null) {
                  return;
               }

               KweebecVoice.HURT_UNTIL.put(var7, var8 + 2500L);
               KweebecVoice.play(var7, var3, var11, KweebecVoice.RND.nextDouble() < (double)0.5F ? "Gasp" : "Groan");
            } catch (Throwable var12) {
               ((HytaleLogger.Api)KweebecVoice.LOG.atFine()).log("[Aetherfolk] kweebec voice (hurt): " + String.valueOf(var12));
            }

         }
      }
   }
}
