package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionChainData;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.HudComponent;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.inventory.InventoryUtils;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Vector3d;

final class DialogueKeys {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final InteractionType[] TYPES;
   static final String[] ROOTS;
   private static final double LEAVE_DISTANCE = (double)2.5F;
   private static final Map<UUID, K> KEYS;
   private static final HudComponent[] HIDE;

   private DialogueKeys() {
   }

   static void forget(UUID var0) {
      GiftRow.forget(var0);
      KEYS.remove(var0);
   }

   static void tick(UUID var0, PlayerRef var1, Player var2, ArchetypeChunk<EntityStore> var3, int var4, Store<EntityStore> var5, ComponentAccessor<EntityStore> var6, Vector3d var7) {
      PageManager var8 = var2.getPageManager();
      boolean var9 = var8 != null && DialogueStyle.isDialogue(var8.getCustomPage());
      DialogueStyle.Rows var10 = DialogueStyle.rows(var0);
      if (var10 != null && var10.hud && !var9) {
         DialogueStyle.hide(var1, var10);
      }

      boolean var11 = var10 != null && var10.hud && var9;
      String var12 = held(var3.getReferenceTo(var4), var6);
      DialogueStyle.held(var0, var12);
      if (var9 && var10 != null) {
         GiftRow.sync(var0, var1, var8, var10, var12);
      }

      K var13 = (K)KEYS.get(var0);
      Interactions var14 = (Interactions)var3.getComponent(var4, Interactions.getComponentType());
      boolean var15 = var14 != null && ROOTS[0].equals(var14.getInteractionId(TYPES[0]));
      if (!var11 || var15 || var13 != null && var13.busy) {
         if (!var11 && var15 && (var13 == null || !var13.busy)) {
            if (var13 == null) {
               var13 = new K();
               KEYS.put(var0, var13);
            }

            var13.busy = true;
            var var22 = var3.getReferenceTo(var4);
            K keys = var13;
            ((EntityStore)var5.getExternalData()).getWorld().execute(() -> {
               try {
                  if (var22.isValid()) {
                     unbind(var22.getStore(), var22, keys);
                  }
               } finally {
                  keys.busy = false;
               }

            });
         }
      } else {
         if (var13 == null) {
            var13 = new K();
            KEYS.put(var0, var13);
         }

         var13.start = new Vector3d(var7);
         var13.busy = true;
         var var17 = var3.getReferenceTo(var4);
         K keys = var13;
         ((EntityStore)var5.getExternalData()).getWorld().execute(() -> {
            try {
               if (var17.isValid()) {
                  bind(var17.getStore(), var17, keys);
               }
            } finally {
               keys.busy = false;
            }

         });
      }

      if (!var11 && var14 != null && !var15 && (var13 == null || !var13.busy)) {
         try {
            for(int var16 = 1; var16 < TYPES.length; ++var16) {
               if (ROOTS[var16].equals(var14.getInteractionId(TYPES[var16]))) {
                  var14.removeInteractionId(TYPES[var16]);
                  HytaleLogger.Api var10000 = (HytaleLogger.Api)LOG.atInfo();
                  InteractionType var10001 = TYPES[var16];
                  var10000.log("[Aetherfolk] gave back a key left over from an older conversation (" + String.valueOf(var10001) + ")");
               }
            }
         } catch (Throwable var20) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] key clean-up: " + String.valueOf(var20));
         }
      }

      if (var11 && var13 != null && var13.start != null && var7 != null) {
         double var21 = Math.hypot(var7.x - var13.start.x, var7.z - var13.start.z);
         long var18 = System.currentTimeMillis();
         if (var21 > (double)2.5F && var18 - var13.leftAt > 1000L) {
            var13.leftAt = var18;
            leave(var3.getReferenceTo(var4), var5, var8);
         }
      }

   }

   private static void bind(Store<EntityStore> var0, Ref<EntityStore> var1, K var2) {
      Interactions var3 = (Interactions)var0.ensureAndGetComponent(var1, Interactions.getComponentType());

      for(int var4 = 0; var4 < TYPES.length; ++var4) {
         String var5 = var3.getInteractionId(TYPES[var4]);
         var2.prev[var4] = ROOTS[var4].equals(var5) ? null : var5;
         var3.setInteractionId(TYPES[var4], ROOTS[var4]);
      }

      var2.bound = true;
      ++var2.binds;
      if (AetherhavenWalkPlugin.config().debug || var2.binds > 3) {
         ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] conversation keys bound (time %d this conversation): left=%s right=%s wheel=%s", var2.binds, var3.getInteractionId(TYPES[0]), var3.getInteractionId(TYPES[1]), var3.getInteractionId(TYPES[2]));
      }

      if (var2.binds > 3) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] something else keeps changing this player's left/right click; the wheel controls may not work with it");
      }

      hideHud(var0, var1, var2);
   }

   private static void hideHud(Store<EntityStore> var0, Ref<EntityStore> var1, K var2) {
      try {
         Player var3 = (Player)var0.getComponent(var1, Player.getComponentType());
         PlayerRef var4 = (PlayerRef)var0.getComponent(var1, PlayerRef.getComponentType());
         if (var3 == null || var4 == null || var2.hidden != null) {
            return;
         }

         var var5 = var3.getHudManager().getVisibleHudComponents();
         var2.hidden = new boolean[HIDE.length];
         ArrayList<HudComponent> var6 = new ArrayList<>();

         for(int var7 = 0; var7 < HIDE.length; ++var7) {
            if (var5.contains(HIDE[var7])) {
               var2.hidden[var7] = true;
               var6.add(HIDE[var7]);
            }
         }

         if (!var6.isEmpty()) {
            var3.getHudManager().hideHudComponents(var4, (HudComponent[])var6.toArray(new HudComponent[0]));
         }
      } catch (Throwable var8) {
         ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] could not hide the hotbar: " + String.valueOf(var8));
      }

   }

   private static void showHud(Store<EntityStore> var0, Ref<EntityStore> var1, K var2) {
      try {
         boolean[] var3 = var2.hidden;
         var2.hidden = null;
         if (var3 == null) {
            return;
         }

         Player var4 = (Player)var0.getComponent(var1, Player.getComponentType());
         PlayerRef var5 = (PlayerRef)var0.getComponent(var1, PlayerRef.getComponentType());
         if (var4 == null || var5 == null) {
            return;
         }

         ArrayList<HudComponent> var6 = new ArrayList<>();

         for(int var7 = 0; var7 < HIDE.length; ++var7) {
            if (var3[var7]) {
               var6.add(HIDE[var7]);
            }
         }

         if (!var6.isEmpty()) {
            var4.getHudManager().showHudComponents(var5, (HudComponent[])var6.toArray(new HudComponent[0]));
         }
      } catch (Throwable var8) {
         ((HytaleLogger.Api)LOG.atFine()).log("[Aetherfolk] could not show the hotbar again: " + String.valueOf(var8));
      }

   }

   private static void unbind(Store<EntityStore> var0, Ref<EntityStore> var1, K var2) {
      Interactions var3 = (Interactions)var0.getComponent(var1, Interactions.getComponentType());
      if (var3 != null) {
         for(int var4 = 0; var4 < TYPES.length; ++var4) {
            if (ROOTS[var4].equals(var3.getInteractionId(TYPES[var4]))) {
               if (var2.prev[var4] != null) {
                  var3.setInteractionId(TYPES[var4], var2.prev[var4]);
               } else {
                  var3.removeInteractionId(TYPES[var4]);
               }

               var2.prev[var4] = null;
            }
         }
      }

      var2.bound = false;
      var2.binds = 0;
      showHud(var0, var1, var2);
      if (AetherhavenWalkPlugin.config().debug) {
         ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] conversation keys given back");
      }

   }

   private static String held(Ref<EntityStore> var0, ComponentAccessor<EntityStore> var1) {
      try {
         ItemContainer var2 = InventoryUtils.getSectionById(var0, -1, var1);
         if (var2 == null) {
            return null;
         } else {
            byte var3 = InventoryUtils.getActiveSlot(var0, -1, var1);
            ItemStack var4 = var2.getItemStack((short)var3);
            return var4 != null && !var4.isEmpty() ? var4.getItemId() : null;
         }
      } catch (Throwable var5) {
         return null;
      }
   }

   private static void pick(PlayerRef var0, Ref<EntityStore> var1) {
      String var2 = DialogueStyle.picked(var0.getUuid());
      if (var2 != null) {
         DialogueStyle.noteClick(var0, var2);
         World var3 = ((EntityStore)var1.getStore().getExternalData()).getWorld();
         var3.execute(() -> {
            if (var1.isValid()) {
               var var2x = var1.getStore();
               Player var3x = (Player)var2x.getComponent(var1, Player.getComponentType());
               PageManager var4 = var3x == null ? null : var3x.getPageManager();
               if (var4 != null && DialogueStyle.isDialogue(var4.getCustomPage())) {
                  var4.clearLegacyCustomPageAcknowledgements();
                  var4.handleLegacyCustomPageEvent(var1, var2x, new CustomPageEvent(CustomPageEventType.Data, var2));
               }
            }
         });
      }
   }

   private static void leave(Ref<EntityStore> var0, Store<EntityStore> var1, PageManager var2) {
      World var3 = ((EntityStore)var1.getExternalData()).getWorld();
      var3.execute(() -> {
         if (var0.isValid()) {
            var var2x = var0.getStore();
            PageManager var3x = var2;
            if (var2 == null) {
               Player var4 = (Player)var2x.getComponent(var0, Player.getComponentType());
               var3x = var4 == null ? null : var4.getPageManager();
            }

            if (var3x != null && DialogueStyle.isDialogue(var3x.getCustomPage())) {
               var3x.handleLegacyCustomPageEvent(var0, var2x, new CustomPageEvent(CustomPageEventType.Dismiss, (String)null));
            }
         }
      });
   }

   static {
      TYPES = new InteractionType[]{InteractionType.Primary, InteractionType.Secondary, InteractionType.SwapFrom};
      ROOTS = new String[]{"AetherWalk_Dlg_Primary", "AetherWalk_Dlg_Secondary", "AetherWalk_Dlg_SwapFrom"};
      KEYS = new ConcurrentHashMap<>();
      HIDE = new HudComponent[]{HudComponent.Hotbar, HudComponent.Health, HudComponent.Stamina, HudComponent.Mana, HudComponent.Oxygen, HudComponent.StatusIcons, HudComponent.Abilities, HudComponent.AmmoIndicator, HudComponent.UtilitySlotSelector, HudComponent.InputBindings, HudComponent.Compass, HudComponent.ObjectivePanel, HudComponent.Speedometer};
   }

   private static final class K {
      volatile boolean bound;
      volatile boolean busy;
      final String[] prev;
      int binds;
      boolean[] hidden;
      Vector3d start;
      volatile long leftAt;

      private K() {
         this.prev = new String[DialogueKeys.TYPES.length];
      }
   }

   static final class Press extends SimpleInstantInteraction {
      static final String TYPE = "AetherWalkDlgPress";
      static final BuilderCodec<Press> CODEC;

      protected void firstRun(InteractionType var1, InteractionContext var2, CooldownHandler var3) {
         try {
            var var4 = var2.getEntity();
            var var5 = var2.getCommandBuffer();
            if (var4 == null || !var4.isValid() || var5 == null) {
               return;
            }

            PlayerRef var6 = (PlayerRef)var5.getComponent(var4, PlayerRef.getComponentType());
            if (var6 == null) {
               return;
            }

            if (AetherhavenWalkPlugin.config().debug) {
               ((HytaleLogger.Api)DialogueKeys.LOG.atInfo()).log("[Aetherfolk] conversation key pressed: " + String.valueOf(var1));
            }

            if (var1 == InteractionType.Secondary) {
               DialogueStyle.Rows var7 = DialogueStyle.rows(var6.getUuid());
               if (var7 != null && var7.hud) {
                  DialogueKeys.leave(var4, var4.getStore(), (PageManager)null);
               }
            } else if (!DialogueAnim.skip(var6.getUuid())) {
               DialogueKeys.pick(var6, var4);
            }
         } catch (Throwable var8) {
            ((HytaleLogger.Api)DialogueKeys.LOG.atWarning()).log("[Aetherfolk] conversation key: " + String.valueOf(var8));
         }

      }

      public String toString() {
         return "AetherWalkDlgPress";
      }

      static {
         CODEC = BuilderCodec.builder(Press.class, Press::new, SimpleInstantInteraction.CODEC).documentation("Aetherfolk: left click picks the highlighted conversation choice, right click leaves the conversation.").build();
      }
   }

   static final class Wheel extends SimpleInstantInteraction {
      static final String TYPE = "AetherWalkDlgWheel";
      static final BuilderCodec<Wheel> CODEC;

      public WaitForDataFrom getWaitForDataFrom() {
         return WaitForDataFrom.Server;
      }

      protected void firstRun(InteractionType var1, InteractionContext var2, CooldownHandler var3) {
         boolean var4 = false;

         try {
            var var5 = var2.getEntity();
            var var6 = var2.getCommandBuffer();
            InteractionChain var7 = var2.getChain();
            InteractionChainData var8 = var7 == null ? null : var7.getChainData();
            int var9 = var8 == null ? -1 : var8.targetSlot;
            if (var5 != null && var5.isValid() && var6 != null && var9 >= 0) {
               PlayerRef var10 = (PlayerRef)var6.getComponent(var5, PlayerRef.getComponentType());
               ItemContainer var11 = InventoryUtils.getSectionById(var5, -1, var6);
               byte var12 = InventoryUtils.getActiveSlot(var5, -1, var6);
               short var13 = var11 == null ? 0 : var11.getCapacity();
               if (var10 != null && var13 > 1 && var9 < var13 && var9 != var12) {
                  int var14 = Math.floorMod(var9 - var12, var13);
                  int var15 = var14 <= var13 / 2 ? var14 : var14 - var13;
                  var4 = DialogueStyle.move(var10, var15);
               }
            }
         } catch (Throwable var16) {
            ((HytaleLogger.Api)DialogueKeys.LOG.atWarning()).log("[Aetherfolk] conversation wheel: " + String.valueOf(var16));
         }

         if (AetherhavenWalkPlugin.config().debug) {
            ((HytaleLogger.Api)DialogueKeys.LOG.atInfo()).log("[Aetherfolk] conversation wheel: " + (var4 ? "moved the highlight" : "not taken (hotbar changes; with the hybrid window open this means the wheel does reach the game)"));
         }

         if (!var4) {
            var2.getState().state = InteractionState.Failed;
         }

      }

      public String toString() {
         return "AetherWalkDlgWheel";
      }

      static {
         CODEC = BuilderCodec.builder(Wheel.class, Wheel::new, SimpleInstantInteraction.CODEC).documentation("Aetherfolk: the scroll wheel moves the highlighted conversation choice; the hotbar stays where it is.").build();
      }
   }
}
