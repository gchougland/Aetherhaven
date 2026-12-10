package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.dialogue.DialogueCatalog;
import com.hexvane.aetherhaven.dialogue.DialogueWorldView;
import com.hexvane.aetherhaven.npc.NpcAnimationPlayback;
import com.hexvane.aetherhaven.npc.NpcDialogueCleanup;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.npc.NpcStandStill;
import com.hexvane.aetherhaven.rts.RtsHostileQuery;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.ui.DialoguePage;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.worldnpc.WorldNpcBinding;
import com.hypixel.hytale.builtin.adventure.npcshop.npc.ActionOpenBarterShop;
import com.hypixel.hytale.builtin.adventure.npcshop.npc.ActionOpenShop;
import com.hypixel.hytale.builtin.adventure.shop.ShopPage;
import com.hypixel.hytale.builtin.weather.components.WeatherTracker;
import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.system.TransformSystems;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.instructions.Action;
import com.hypixel.hytale.server.npc.instructions.ActionList;
import com.hypixel.hytale.server.npc.instructions.Instruction;
import com.hypixel.hytale.server.npc.role.Role;
import com.hypixel.hytale.server.npc.systems.RoleSystems;
import com.hypixel.hytale.server.npc.systems.SteeringSystem;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

final class NeighbourTalk {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String TREE_PREFIX = "aetherwalk_neighbour_";
   static final String CONDITION_HAS_SHOP = "aetherwalk_npc_has_shop";
   static final String ACTION_OPEN_SHOP = "aetherwalk_open_shop";
   static final String[] VOICES = new String[]{"kweebec", "vulpin", "feran"};
   static final String VOICE_SHOPKEEPER = "shopkeeper";
   static final String VOICE_GENERIC = "generic";
   static final String[] ALL_VOICES = new String[]{"kweebec", "vulpin", "feran", "shopkeeper", "generic"};
   private static boolean started;
   private static boolean hooked;
   private static final Map<String, RoleInfo> ROLES = new ConcurrentHashMap<>();
   private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();
   private static final Map<UUID, Long> OPENED = new ConcurrentHashMap<>();

   static void gone(UUID var0) {
      if (var0 != null) {
         OPENED.remove(var0);
      }
   }

   static boolean justOpened(UUID var0) {
      Long var1 = (Long)OPENED.get(var0);
      return var1 != null && System.currentTimeMillis() - var1 < 4000L;
   }

   static void touch(UUID var0) {
      OPENED.put(var0, System.currentTimeMillis());
   }

   private NeighbourTalk() {
   }

   static synchronized void start(Config var0) {
      if (!started && var0 != null && var0.neighbourTalk) {
         started = true;

         try {
            EntityStore.REGISTRY.registerSystem(new UseSystem());
            EntityStore.REGISTRY.registerSystem(new PromptSystem());
            EntityStore.REGISTRY.registerSystem(new HoldSystem());
         } catch (Throwable var8) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] neighbour talk could not register its systems: " + String.valueOf(var8));
            return;
         }

         for(long var4 : new long[]{0L, 2000L, 6000L, 15000L, 40000L}) {
            try {
               HytaleServer.get().getTaskScheduler().schedule(NeighbourTalk::hook, var4, TimeUnit.MILLISECONDS);
            } catch (Throwable var7) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] neighbour talk could not be scheduled: " + String.valueOf(var7));
            }
         }

      }
   }

   private static synchronized void hook() {
      if (!hooked) {
         try {
            AetherhavenPlugin var0 = AetherhavenPlugin.get();
            if (var0 == null || var0.getDialogueActionRegistry() == null || var0.getDialogueConditionRegistry() == null) {
               return;
            }

            var0.getDialogueConditionRegistry().register("aetherwalk_npc_has_shop", (var0x, var1x, var2, var3) -> {
               RoleInfo var4 = infoFor(var3, var2);
               return var4 != null && var4.hasShop();
            });
            var0.getDialogueActionRegistry().register("aetherwalk_open_shop", (var0x, var1x, var2, var3, var4) -> {
               RoleInfo var5 = infoFor(var4, var2);
               if (var5 != null && var5.hasShop()) {
                  if ("barter".equals(var5.shopKind)) {
                     var3.setOpenBarterShopAfterClose(var5.shopId);
                  } else {
                     String var6 = var5.shopId;
                     var3.setAfterClose(() -> openShopPage(var1x, var2, var6));
                  }

               }
            });
            hooked = true;
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] neighbour talk is on (dialogue condition + action registered)");
         } catch (Throwable var1) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] neighbour talk could not register with Aetherhaven's dialogue: " + String.valueOf(var1));
         }

      }
   }

   private static void openShopPage(Ref<EntityStore> var0, Store<EntityStore> var1, String var2) {
      try {
         if (var0 == null || !var0.isValid()) {
            return;
         }

         Player var3 = (Player)var1.getComponent(var0, Player.getComponentType());
         PlayerRef var4 = (PlayerRef)var1.getComponent(var0, PlayerRef.getComponentType());
         if (var3 != null && var4 != null) {
            var3.getPageManager().openCustomPage(var0, var1, new ShopPage(var4, var2));
         }
      } catch (Throwable var5) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] neighbour shop could not open: " + String.valueOf(var5));
      }

   }

   @Nullable
   static RoleInfo infoFor(@Nullable Ref<EntityStore> var0, @Nonnull Store<EntityStore> var1) {
      if (var0 != null && var0.isValid()) {
         NPCComponent var2 = (NPCComponent)var1.getComponent(var0, NPCComponent.getComponentType());
         if (var2 != null && var2.getRoleName() != null && var2.getRole() != null) {
            String var3 = var2.getRoleName().trim();
            RoleInfo var4 = (RoleInfo)ROLES.get(var3);
            if (var4 != null) {
               return var4;
            } else {
               Config var5 = AetherhavenWalkPlugin.config();
               String var6 = var3.toLowerCase(Locale.ROOT);
               String[] var7 = findShop(var2.getRole());
               boolean var8 = containsAny(var6, split(var5.neighbourRoles));
               boolean var9 = containsAny(var6, split(var5.neighbourSkip)) || var6.startsWith("aetherhaven");
               boolean var10 = false;

               try {
                  var10 = RtsHostileQuery.isAggressiveNpc(var0, var1);
               } catch (Throwable var14) {
               }

               boolean var11 = !var9 && !var10 && (var8 || var7 != null);
               String var12 = voiceFor(var6, var7 != null);
               RoleInfo var13 = new RoleInfo(var3, var11, var12, var7 == null ? null : var7[0], var7 == null ? null : var7[1]);
               ROLES.put(var3, var13);
               if (LOGGED.add(var3)) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] neighbour talk: role " + var3 + " -> " + (var11 ? "talks (voice " + var12 + (var7 != null ? ", shop " + var7[0] + " " + var7[1] : "") + ")" : "left alone (" + (var9 ? "skip list/Aetherhaven" : (var10 ? "aggressive" : "not on the list, no shop")) + ")"));
               }

               return var13;
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static boolean isAetherhavenOwn(@Nonnull Ref<EntityStore> var0, @Nonnull Store<EntityStore> var1) {
      try {
         return var1.getComponent(var0, TownVillagerBinding.getComponentType()) != null || var1.getComponent(var0, TownsfolkCharacterBinding.getComponentType()) != null || var1.getComponent(var0, WorldNpcBinding.getComponentType()) != null;
      } catch (Throwable var3) {
         return false;
      }
   }

   static String voiceFor(String var0, boolean var1) {
      for(String var5 : VOICES) {
         if (var0.contains(var5)) {
            return var5;
         }
      }

      return var1 ? "shopkeeper" : "generic";
   }

   static boolean containsAny(String var0, String[] var1) {
      for(String var5 : var1) {
         if (!var5.isEmpty() && var0.contains(var5)) {
            return true;
         }
      }

      return false;
   }

   static String[] split(String var0) {
      if (var0 == null) {
         return new String[0];
      } else {
         ArrayList<String> var1 = new ArrayList<>();

         for(String var5 : var0.split(",")) {
            String var6 = var5.trim().toLowerCase(Locale.ROOT);
            if (!var6.isEmpty()) {
               var1.add(var6);
            }
         }

         return (String[])var1.toArray(new String[0]);
      }
   }

   @Nullable
   static String[] findShop(@Nonnull Role var0) {
      try {
         var var1 = Collections.newSetFromMap(new IdentityHashMap<>());
         String[] var2 = walk(var0.getInteractionInstruction(), var1, 0);
         if (var2 == null) {
            var2 = walk(var0.getRootInstruction(), var1, 0);
         }

         return var2;
      } catch (Throwable var3) {
         return null;
      }
   }

   @Nullable
   private static String[] walk(@Nullable Instruction var0, Set<Object> var1, int var2) throws Exception {
      if (var0 != null && var2 <= 12 && var1.add(var0)) {
         Object var3 = field(Instruction.class, var0, "actions");
         if (var3 instanceof ActionList) {
            Object var4 = field(ActionList.class, var3, "actions");
            if (var4 instanceof Action[]) {
               Action[] var5 = (Action[])var4;

               for(Action var9 : var5) {
                  if (var9 instanceof ActionOpenBarterShop) {
                     String var10 = (String)field(ActionOpenBarterShop.class, var9, "shopId");
                     if (var10 != null && !var10.isBlank()) {
                        return new String[]{"barter", var10.trim()};
                     }
                  } else if (var9 instanceof ActionOpenShop) {
                     String var17 = (String)field(ActionOpenShop.class, var9, "shopId");
                     if (var17 != null && !var17.isBlank()) {
                        return new String[]{"shop", var17.trim()};
                     }
                  }
               }
            }
         }

         Object var11 = field(Instruction.class, var0, "instructionList");
         if (var11 instanceof Instruction[]) {
            Instruction[] var12 = (Instruction[])var11;

            for(Instruction var16 : var12) {
               String[] var18 = walk(var16, var1, var2 + 1);
               if (var18 != null) {
                  return var18;
               }
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static Object field(Class<?> var0, Object var1, String var2) throws Exception {
      Field var3 = var0.getDeclaredField(var2);
      var3.setAccessible(true);
      return var3.get(var1);
   }

   static String timeKey(float var0) {
      return var0 >= 0.25F && var0 < 0.75F ? "day" : "night";
   }

   static String entryNode(boolean var0, float var1, int var2) {
      String var3 = var0 ? "rain" : timeKey(var1);
      return "hello_" + var3 + "_" + (1 + Math.floorMod(var2, 3));
   }

   @Nullable
   static String pickEntry(Collection<String> var0, boolean var1, float var2, int var3) {
      String var10000 = var1 ? "rain" : timeKey(var2);
      String var4 = "hello_" + var10000 + "_";
      ArrayList<String> var5 = new ArrayList<>();

      for(String var7 : var0) {
         if (var7 != null && var7.startsWith(var4)) {
            var5.add(var7);
         }
      }

      if (var5.isEmpty()) {
         return null;
      } else {
         Collections.sort(var5);
         return (String)var5.get(Math.floorMod(var3, var5.size()));
      }
   }

   private static boolean raining(Store<EntityStore> var0, Ref<EntityStore> var1) {
      try {
         WeatherTracker var2 = (WeatherTracker)var0.getComponent(var1, WeatherTracker.getComponentType());
         if (var2 == null) {
            return false;
         } else {
            Weather var3 = (Weather)Weather.getAssetMap().getAsset(var2.getWeatherIndex());
            if (var3 != null && var3.getId() != null) {
               String var4 = var3.getId().toLowerCase(Locale.ROOT);
               return var4.contains("rain") || var4.contains("storm") || var4.contains("thunder") || var4.contains("drizzle");
            } else {
               return false;
            }
         }
      } catch (Throwable var5) {
         return false;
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

   static boolean animatedFor(Ref<EntityStore> var0, Store<EntityStore> var1, RoleInfo var2) {
      Config var3 = AetherhavenWalkPlugin.config();
      boolean var4 = false;
      String var5 = "?";

      try {
         var4 = NpcFaceVisuals.supportsFaceExpressions(var0, var1);
         ModelComponent var6 = (ModelComponent)var1.getComponent(var0, ModelComponent.getComponentType());
         if (var6 != null && var6.getModel() != null) {
            var5 = String.valueOf(var6.getModel().getModelAssetId());
         }
      } catch (Throwable var7) {
      }

      if (LOGGED.add("anim-" + var2.role)) {
         HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
         String var10001 = var2.role;
         var10000.log("[Aetherfolk] neighbour talk: role " + var10001 + " model " + var5 + " -> " + (!var3.neighbourAnimate ? "animation off in the settings" : (var4 ? "face rig: mouth, face and body animation" : "no face rig: no mouth or body animation")));
      }

      return var3.neighbourAnimate && var4;
   }

   private static void open(Ref<EntityStore> var0, Ref<EntityStore> var1, Store<EntityStore> var2, RoleInfo var3) {
      AetherhavenPlugin var4 = AetherhavenPlugin.get();
      if (var4 != null) {
         DialogueCatalog var5 = var4.getDialogueCatalog();
         boolean var6 = KweebecVoice.takesOver(var1, var2);
         boolean var7 = animatedFor(var1, var2, var3) && !var6;
         if (LOGGED.add("voice-" + var3.role)) {
            HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
            String var10001 = var3.role;
            var10000.log("[Aetherfolk] neighbour talk: role " + var10001 + " speaks with " + (var6 ? "the Kweebec voice pack" : (var7 ? "Aetherhaven's villager voice clips" : "no voice clips")) + " (Kweebec voices " + (AetherhavenWalkPlugin.config().kweebecVoice ? "on" : "off") + ")");
         }

         String var8 = var7 ? "" : "_plain";
         String var9 = "aetherwalk_neighbour_" + var3.voice + var8;
         if (var5.get(var9) == null) {
            var9 = "aetherwalk_neighbour_generic" + var8;
         }

         if (var5.get(var9) == null) {
            if (LOGGED.add("missing-tree")) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] neighbour talk: dialogue tree " + var9 + " is not loaded (Aetherhaven read its dialogue folder before our pack was added?)");
            }

         } else {
            try {
               PlayerRef var11 = (PlayerRef)var2.getComponent(var0, PlayerRef.getComponentType());
               if (var11 != null) {
                  OPENED.put(var11.getUuid(), System.currentTimeMillis());
               }
            } catch (Throwable var15) {
            }

            String var16 = pickEntry(var5.get(var9).getNodes().keySet(), raining(var2, var0), dayProgress(var2), ThreadLocalRandom.current().nextInt(1000));
            if (var16 == null || var5.get(var9).getNode(var16) == null) {
               var16 = var5.get(var9).entryOrDefault();
            }

            World var13 = ((EntityStore)var2.getExternalData()).getWorld();
            DialogueWorldView var14 = var4.createDialogueWorldView(var13, var1);
            String treeId = var9;
            String entryNode = var16;
            var13.execute(() -> {
               if (var0.isValid() && var1.isValid()) {
                  Player player = (Player)var2.getComponent(var0, Player.getComponentType());
                  PlayerRef var9x = (PlayerRef)var2.getComponent(var0, PlayerRef.getComponentType());
                  if (player != null && var9x != null && !(player.getPageManager().getCustomPage() instanceof DialoguePage)) {
                     try {
                        player.getPageManager().openCustomPage(var0, var2, new DialoguePage(var9x, var5, var14, treeId, entryNode, var1));
                        NpcDialogueCleanup.scheduleEnterInteraction(var1, var0, var2);
                     } catch (Throwable var11) {
                        HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atWarning();
                        String var10001 = var3.role;
                        var10000.log("[Aetherfolk] neighbour talk could not open the dialogue for " + var10001 + ": " + String.valueOf(var11));
                     }

                  }
               }
            });
         }
      }
   }

   static final class RoleInfo {
      final String role;
      final boolean eligible;
      final String voice;
      final String shopKind;
      final String shopId;

      RoleInfo(String var1, boolean var2, String var3, String var4, String var5) {
         this.role = var1;
         this.eligible = var2;
         this.voice = var3;
         this.shopKind = var4;
         this.shopId = var5;
      }

      boolean hasShop() {
         return this.shopId != null && !this.shopId.isEmpty();
      }
   }

   private static final class UseSystem extends EntityEventSystem<EntityStore, UseEntityEvent.Pre> {
      UseSystem() {
         super(UseEntityEvent.Pre.class);
      }

      @Nonnull
      public Query<EntityStore> getQuery() {
         return Archetype.<EntityStore>empty();
      }

      public void handle(int var1, @Nonnull ArchetypeChunk<EntityStore> var2, @Nonnull Store<EntityStore> var3, @Nonnull CommandBuffer<EntityStore> var4, @Nonnull UseEntityEvent.Pre var5) {
         try {
            if (var5.isCancelled() || var5.getInteractionType() != InteractionType.Use) {
               return;
            }

            Config var6 = AetherhavenWalkPlugin.config();
            if (!var6.neighbourTalk || !Switches.npcs()) {
               return;
            }

            var var7 = var5.getTargetEntity();
            var var8 = var5.getContext().getEntity();
            if (var7 == null || !var7.isValid() || var8 == null || !var8.isValid()) {
               return;
            }

            if (var3.getComponent(var8, PlayerRef.getComponentType()) == null) {
               return;
            }

            if (NeighbourTalk.isAetherhavenOwn(var7, var3)) {
               return;
            }

            RoleInfo var9 = NeighbourTalk.infoFor(var7, var3);
            if (var9 == null || !var9.eligible) {
               return;
            }

            var5.setCancelled(true);
            NeighbourTalk.open(var8, var7, var3, var9);
         } catch (Throwable var10) {
            ((HytaleLogger.Api)NeighbourTalk.LOG.atWarning()).log("[Aetherfolk] neighbour talk failed on Use: " + String.valueOf(var10));
         }

      }
   }

   private static final class HoldSystem extends EntityTickingSystem<EntityStore> {
      private final Set<Dependency<EntityStore>> deps;
      private static final long LET_GO_MS = 600L;
      private static final long GIVE_UP_MS = 600000L;
      private final Map<Ref<EntityStore>, Long> held;
      private final Map<Ref<EntityStore>, Long> since;

      private HoldSystem() {
         this.deps = Set.of(new SystemDependency<>(Order.AFTER, RoleSystems.BehaviourTickSystem.class), new SystemDependency<>(Order.AFTER, SteeringSystem.class), new SystemDependency<>(Order.AFTER, RoleSystems.PostBehaviourSupportTickSystem.class), new SystemDependency<>(Order.BEFORE, TransformSystems.EntityTrackerUpdate.class));
         this.held = new ConcurrentHashMap<>();
         this.since = new ConcurrentHashMap<>();
      }

      @Nonnull
      public Set<Dependency<EntityStore>> getDependencies() {
         return this.deps;
      }

      @Nonnull
      public Query<EntityStore> getQuery() {
         return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
      }

      public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
         if (!this.held.isEmpty() || !TalkLife.BY_NPC.isEmpty()) {
            try {
               Config var6 = AetherhavenWalkPlugin.config();
               var var7 = var3.getReferenceTo(var2);
               long var8 = System.currentTimeMillis();
               Long var10 = (Long)this.held.get(var7);
               TalkLife.Talk var11 = (TalkLife.Talk)TalkLife.BY_NPC.get(var7);
               boolean var12 = var6.neighbourTalk && var6.neighbourHold && Switches.npcs() && var11 != null && var8 - var11.seen < 1500L;
               if (var12) {
                  if (var10 == null) {
                     if (var3.getArchetype().contains(Frozen.getComponentType()) || NeighbourTalk.isAetherhavenOwn(var7, var4)) {
                        return;
                     }

                     RoleInfo var13 = NeighbourTalk.infoFor(var7, var4);
                     if (var13 == null || !var13.eligible) {
                        return;
                     }

                     this.held.put(var7, var8);
                     this.since.put(var7, var8);
                     turnToPlayer((TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType()), var11, var1);
                     NpcStandStill.freeze(var7, var5);
                     NpcStandStill.clearResidualMotion(var4, var7, var5);
                     NpcAnimationPlayback.stop(var7, AnimationSlot.Movement, var5);
                  } else {
                     this.held.put(var7, var8);
                     turnToPlayer((TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType()), var11, var1);
                     Long var15 = (Long)this.since.get(var7);
                     if (var15 != null && var8 - var15 > 600000L) {
                        this.thaw(var7, var5);
                     }
                  }

                  return;
               }

               if (var10 != null && var8 - var10 > 600L) {
                  this.thaw(var7, var5);
               }
            } catch (Throwable var14) {
               if (NeighbourTalk.LOGGED.add("hold-error")) {
                  ((HytaleLogger.Api)NeighbourTalk.LOG.atWarning()).log("[Aetherfolk] neighbour hold failed: " + String.valueOf(var14));
               }
            }

         }
      }

      private static void turnToPlayer(TransformComponent var0, TalkLife.Talk var1, float var2) {
         if (var0 != null && var1 != null) {
            Vector3d var3 = var0.getPosition();
            double var4 = var1.px - var3.x;
            double var6 = var1.pz - var3.z;
            if (!(var4 * var4 + var6 * var6 < 0.04)) {
               double var8 = (double)PhysicsMath.headingFromDirection(var4, var6);
               double var10 = (double)var0.getRotation().yaw();
               double var12 = GazeBrain.wrap(var8 - var10);
               double var14 = Math.toRadians((double)220.0F) * (double)Math.max(var2, 0.001F);
               double var16 = Math.abs(var12) <= var14 ? var12 : Math.signum(var12) * var14;
               var0.getRotation().setYaw((float)GazeBrain.wrap(var10 + var16));
            }
         }
      }

      private void thaw(Ref<EntityStore> var1, CommandBuffer<EntityStore> var2) {
         this.held.remove(var1);
         this.since.remove(var1);
         var2.tryRemoveComponent(var1, Frozen.getComponentType());
      }
   }

   private static final class PromptSystem extends EntityTickingSystem<EntityStore> {
      private final Map<Ref<EntityStore>, Integer> tries = new ConcurrentHashMap<>();
      private final Set<Ref<EntityStore>> TAGGED = ConcurrentHashMap.newKeySet();

      @Nonnull
      public Query<EntityStore> getQuery() {
         return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
      }

      public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
         try {
            Config var6 = AetherhavenWalkPlugin.config();
            var var7 = var3.getReferenceTo(var2);
            if (!var6.neighbourTalk || !var6.neighbourPrompt || !Switches.npcs()) {
               if (!this.TAGGED.isEmpty() && this.TAGGED.remove(var7)) {
                  var5.tryRemoveComponent(var7, Interactable.getComponentType());
                  this.tries.remove(var7);
               }

               return;
            }

            Integer var8 = (Integer)this.tries.get(var7);
            if (var8 != null && var8 < 0) {
               return;
            }

            if (this.tries.size() > 8192) {
               this.tries.keySet().removeIf((var0) -> !var0.isValid());
            }

            if (var3.getArchetype().contains(Interactable.getComponentType()) || NeighbourTalk.isAetherhavenOwn(var7, var4)) {
               this.tries.put(var7, -1);
               return;
            }

            RoleInfo var9 = NeighbourTalk.infoFor(var7, var4);
            if (var9 == null) {
               int var10 = var8 == null ? 1 : var8 + 1;
               this.tries.put(var7, var10 > 20 ? -1 : var10);
               return;
            }

            this.tries.put(var7, -1);
            if (var9.eligible) {
               var5.ensureComponent(var7, Interactable.getComponentType());
               this.TAGGED.add(var7);
            }
         } catch (Throwable var11) {
            if (NeighbourTalk.LOGGED.add("prompt-error")) {
               ((HytaleLogger.Api)NeighbourTalk.LOG.atWarning()).log("[Aetherfolk] neighbour talk prompt failed: " + String.valueOf(var11));
            }
         }

      }
   }
}
