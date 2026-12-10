package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.autonomy.VillagerAutonomyState;
import com.hexvane.aetherhaven.autonomy.VillagerLifeVisuals;
import com.hexvane.aetherhaven.npc.NpcAnimationPlayback;
import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.speech.DialogueMessagePlainText;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.CraftRecipeEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent.Hotbar;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class Reactions extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long CHECK_MS = 500L;
   private static final Random RND = new Random();
   private static final Map<UUID, Watch> PLAYERS = new ConcurrentHashMap<>();
   static final Map<Ref<EntityStore>, Map<String, Long>> NPC_NEXT = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, Object[]> CRAFTED = new ConcurrentHashMap<>();
   private static int logged;
   private boolean warned;
   private int sweep;

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(PlayerRef.getComponentType(), TransformComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.reactions && Switches.npcs()) {
         try {
            PlayerRef var7 = (PlayerRef)var3.getComponent(var2, PlayerRef.getComponentType());
            if (var7 == null) {
               return;
            }

            long var8 = System.currentTimeMillis();
            Watch var10 = (Watch)PLAYERS.computeIfAbsent(var7.getUuid(), (var0) -> new Watch());
            if (var8 < var10.nextCheck) {
               return;
            }

            var10.nextCheck = var8 + 500L;
            if ((++this.sweep & 1023) == 0) {
               NPC_NEXT.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
               CRAFTED.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            }

            var var11 = var3.getReferenceTo(var2);
            TransformComponent var12 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
            World var13 = ((EntityStore)var4.getExternalData()).getWorld();
            if (var12 == null || var13 == null) {
               return;
            }

            Vector3d var14 = var12.getPosition();
            InventoryComponent.Hotbar var15 = (InventoryComponent.Hotbar)var4.getComponent(var11, Hotbar.getComponentType());
            ItemStack var16 = var15 == null ? null : var15.getActiveItem();
            String var17 = var16 != null && !ItemStack.isEmpty(var16) && var16.getItemId() != null ? var16.getItemId() : "";
            boolean var18 = !var17.equals(var10.held);
            var10.held = var17;
            String var19 = "";
            ActiveAnimationComponent var20 = (ActiveAnimationComponent)var4.getComponent(var11, ActiveAnimationComponent.getComponentType());
            if (var20 != null) {
               String[] var21 = var20.getActiveAnimations();
               int var22 = AnimationSlot.Emote.ordinal();
               var19 = var21 != null && var22 < var21.length && var21[var22] != null ? var21[var22] : "";
            }

            boolean var31 = !var19.isBlank() && !var19.equals(var10.emote);
            var10.emote = var19;
            Object[] var32 = CRAFTED.get(var11);
            boolean var23 = false;
            if (var32 != null) {
               int var24 = windows(var4, var11);
               if (var32[2] == null) {
                  var32[2] = var24;
                  var32[3] = new double[]{var14.x, var14.z};
               }

               double[] var25 = (double[])var32[3];
               double var26 = Math.hypot(var14.x - var25[0], var14.z - var25[1]);
               long var28 = var8 - (Long)var32[1];
               if (var28 > 90000L) {
                  CRAFTED.remove(var11);
               } else if (var24 == 0 || var24 < (Integer)var32[2] || var26 > (double)2.5F) {
                  CRAFTED.remove(var11);
                  var23 = true;
               }
            }

            if (var23) {
               this.react(var6, var4, var5, var13, var11, var7, var14, var8, var10, "craft", (String)var32[0]);
            } else if (var31) {
               this.react(var6, var4, var5, var13, var11, var7, var14, var8, var10, "emote", var19);
            } else if (var18 && !var17.isEmpty()) {
               String var33 = kindOf(var6, var17);
               if (var33 != null) {
                  this.react(var6, var4, var5, var13, var11, var7, var14, var8, var10, var33, var17);
               }
            }
         } catch (Throwable var30) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] reactions problem (first shown; villagers carry on): " + String.valueOf(var30));
            }
         }

      }
   }

   private static int windows(Store<EntityStore> var0, Ref<EntityStore> var1) {
      try {
         Player var2 = (Player)var0.getComponent(var1, Player.getComponentType());
         return var2 != null && var2.getWindowManager() != null ? var2.getWindowManager().getWindows().size() : -1;
      } catch (Throwable var3) {
         return -1;
      }
   }

   private static boolean any(String var0, String var1) {
      if (var1 == null) {
         return false;
      } else {
         for(String var5 : var1.split(",")) {
            String var6 = var5.trim().toLowerCase(Locale.ROOT);
            if (!var6.isEmpty() && var0.contains(var6)) {
               return true;
            }
         }

         return false;
      }
   }

   static String kindOf(Config var0, String var1) {
      try {
         Item var2 = (Item)Item.getAssetMap().getAsset(var1);
         String var3 = var1.toLowerCase(Locale.ROOT);
         if (any(var3, var0.reactToolWords)) {
            return "tool";
         }

         if (any(var3, var0.reactMineWords)) {
            return "mine";
         }

         if (any(var3, var0.reactChopWords)) {
            return "chop";
         }

         if (any(var3, var0.reactDigWords)) {
            return "dig";
         }

         if (any(var3, var0.reactFarmWords)) {
            return "farm";
         }

         if (var2 != null && var2.getWeapon() != null || var3.startsWith("weapon_")) {
            return "weapon";
         }
      } catch (Throwable var4) {
      }

      return null;
   }

   private void react(Config var1, Store<EntityStore> var2, CommandBuffer<EntityStore> var3, World var4, Ref<EntityStore> var5, PlayerRef var6, Vector3d var7, long var8, Watch var10, String var11, String var12) {
      Long var13 = (Long)var10.nextReact.get(var11);
      if (var13 == null || var8 >= var13) {
         var var14 = speaker(var1, var2, var5, var7, var8, var11);
         if (var14 != null && !(RND.nextDouble() >= var1.reactChance)) {
            var10.nextReact.put(var11, var8 + (long)(var1.reactPlayerSeconds * (double)1000.0F));
            NPC_NEXT.computeIfAbsent(var14, (var0) -> new ConcurrentHashMap<>()).put(var11, var8 + (long)(var1.reactVillagerSeconds * (double)1000.0F));
            Voice.hold(var14, "reaction", 2500L, var8);
            UUIDComponent var15 = (UUIDComponent)var2.getComponent(var14, UUIDComponent.getComponentType());
            boolean var16 = var15 != null && TalkLife.hasMet(var6.getUuid(), var15.getUuid());
            String var17 = var6.getLanguage();
            LookFocus.set(var14, var5, var8 + 3500L);
            switch (var11) {
               case "emote":
                  NPCComponent var25 = (NPCComponent)var2.getComponent(var14, NPCComponent.getComponentType());
                  if (var25 == null) {
                     return;
                  }

                  if (!var12.toLowerCase(Locale.ROOT).contains("wave") && !var12.toLowerCase(Locale.ROOT).contains("greet")) {
                     VillagerLifeVisuals.ambient(var14, RND.nextBoolean() ? "Laugh" : "Surprise", var2);
                  } else {
                     NpcAnimationPlayback.play(var14, var25, AnimationSlot.Status, "Wave", var3);
                     AhBusy.claimWave(var14, 2500L);
                  }

                  if (RND.nextDouble() < 0.6) {
                     BubbleLines.Line var21 = LineBook.say(LineBook.who(var14, var2), "r_emote", (String)null, RND);
                     if (var21 != null) {
                        HytaleServer.get().getTaskScheduler().schedule(() -> var4.execute(() -> {
                              if (var14.isValid() && var5.isValid() && !Bubbles.speaking(var14)) {
                                 WalkBy.say(var14, var5, var21, var4, true);
                              }

                           }), 900L, TimeUnit.MILLISECONDS);
                     }
                  }
                  break;
               case "craft":
                  BubbleLines.Line var24 = LineBook.lineOr(var14, var2, "r_craft", itemName(var12, var17), RND, ReactLines.CRAFT);
                  var4.execute(() -> {
                     if (var14.isValid()) {
                        WalkBy.say(var14, var5, var24, var4);
                     }
                  });
                  break;
               case "weapon":
                  BubbleLines.Line var20 = LineBook.lineOr(var14, var2, var16 ? "r_weapon_friend" : "r_weapon", itemName(var12, var17), RND, var16 ? ReactLines.WEAPON_FRIEND : ReactLines.WEAPON);
                  var4.execute(() -> {
                     if (var14.isValid()) {
                        WalkBy.say(var14, var5, var20, var4);
                     }

                  });
                  break;
               default:
                  List<BubbleLines.Line> var10000;
                  switch (var11) {
                     case "mine" -> var10000 = ReactLines.MINE;
                     case "chop" -> var10000 = ReactLines.CHOP;
                     case "dig" -> var10000 = ReactLines.DIG;
                     case "farm" -> var10000 = ReactLines.FARM;
                     default -> var10000 = ReactLines.TOOL;
                  }

                  var var26 = var10000;
                  String var29;
                  switch (var11) {
                     case "mine" -> var29 = "r_mine";
                     case "chop" -> var29 = "r_chop";
                     case "dig" -> var29 = "r_dig";
                     case "farm" -> var29 = "r_farm";
                     default -> var29 = "r_tool";
                  }

                  String var27 = var29;
                  BubbleLines.Line var28 = LineBook.lineOr(var14, var2, var27, itemName(var12, var17), RND, var26);
                  var4.execute(() -> {
                     if (var14.isValid()) {
                        WalkBy.say(var14, var5, var28, var4);
                     }

                  });
            }

            if (var1.lookDebug && logged++ < 40) {
               ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] reaction: a villager reacts to " + var11 + " (" + var12 + ")");
            }

         }
      }
   }

   static double lively(Store<EntityStore> var0, Ref<EntityStore> var1, long var2) {
      double var4 = (double)1.0F;

      try {
         if (Ambience.isNight(Thoughts.dayProgress(var0))) {
            var4 *= 0.4;
         }

         VillagerAutonomyState var6 = (VillagerAutonomyState)var0.getComponent(var1, VillagerAutonomyState.getComponentType());
         if (var6 != null && var6.getPhase() == 2) {
            var4 *= 0.6;
         }

         if (ShopWatch.inShop(var1, var0)) {
            var4 *= 1.4;
         }
      } catch (Throwable var7) {
      }

      return var4;
   }

   static Ref<EntityStore> speaker(Config var0, Store<EntityStore> var1, Ref<EntityStore> var2, Vector3d var3, long var4, String var6) {
      SpatialResource<Ref<EntityStore>, EntityStore> var7 = var1.getResource(NPCPlugin.get().getNpcSpatialResource());
      if (var7 == null) {
         return null;
      } else {
         List<Ref<EntityStore>> var8 = SpatialResource.getThreadLocalReferenceList();
         var7.getSpatialStructure().collect(var3, var0.reactRange, var8);
         Ref<EntityStore> var9 = null;
         double var10 = Double.MAX_VALUE;

         for(Ref<EntityStore> var16 : new ArrayList<>(var8)) {
            if (var16 != null && var16.isValid() && (var1.getComponent(var16, TownVillagerBinding.getComponentType()) != null || var1.getComponent(var16, TownsfolkCharacterBinding.getComponentType()) != null)) {
               var var17 = NPC_NEXT.get(var16);
               Long var18 = var17 == null ? null : (Long)var17.get(var6);
               if (var18 == null || var4 >= var18) {
                  NPCComponent var19 = (NPCComponent)var1.getComponent(var16, NPCComponent.getComponentType());
                  TransformComponent var20 = (TransformComponent)var1.getComponent(var16, TransformComponent.getComponentType());
                  if (var19 != null && var20 != null && !NpcFaceVisuals.isInInteractionDialogue(var16, var19) && !Gossip.inChat(var16) && !Alarm.PANIC.containsKey(var16) && !TalkLife.BY_NPC.containsKey(var16) && !"alarm".equals(Voice.holder(var16, var4)) && !"gossip".equals(Voice.holder(var16, var4))) {
                     double var21 = var20.getPosition().distanceSquared(var3);
                     if (var21 < var10 && Sight.sees(var16, var20.getPosition(), var2, var1, (double)180.0F)) {
                        var10 = var21;
                        var9 = var16;
                     }
                  }
               }
            }
         }

         return var9;
      }
   }

   static String itemName(String var0, String var1) {
      if (var0 != null && !var0.isBlank()) {
         try {
            Item var2 = (Item)Item.getAssetMap().getAsset(var0);
            if (var2 != null && var2.getTranslationMessage() != null) {
               String var3 = DialogueMessagePlainText.resolve(var2.getTranslationMessage(), var1 == null ? "en-US" : var1);
               if (var3 != null && !var3.isBlank() && !var3.contains(".")) {
                  return var3.trim();
               }
            }
         } catch (Throwable var5) {
         }

         String[] var6 = var0.split("_");
         StringBuilder var7 = new StringBuilder();

         for(int var4 = var6.length - 1; var4 >= 1; --var4) {
            if (var7.length() > 0) {
               var7.append(' ');
            }

            var7.append(var6[var4]);
         }

         return var7.length() == 0 ? var0 : var7.toString();
      } else {
         return null;
      }
   }

   private static final class Watch {
      long nextCheck;
      String held = "";
      String emote = "";
      final Map<String, Long> nextReact = new ConcurrentHashMap<>();
   }

   static final class CraftWatch extends EntityEventSystem<EntityStore, CraftRecipeEvent.Post> {
      CraftWatch() {
         super(CraftRecipeEvent.Post.class);
      }

      @Nonnull
      public Query<EntityStore> getQuery() {
         return Archetype.<EntityStore>empty();
      }

      public void handle(int var1, @Nonnull ArchetypeChunk<EntityStore> var2, @Nonnull Store<EntityStore> var3, @Nonnull CommandBuffer<EntityStore> var4, @Nonnull CraftRecipeEvent.Post var5) {
         try {
            var var6 = var2.getReferenceTo(var1);
            CraftingRecipe var7 = var5.getCraftedRecipe();
            String var8 = var7 != null && var7.getPrimaryOutput() != null ? var7.getPrimaryOutput().getItemId() : null;
            if (var6 != null && var8 != null && var3.getComponent(var6, PlayerRef.getComponentType()) != null) {
               Reactions.CRAFTED.put(var6, new Object[]{var8, System.currentTimeMillis(), null, null});
            }
         } catch (Throwable var9) {
         }

      }
   }
}
