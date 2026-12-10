package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockMount;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.protocol.CombatTextEntityUIAnimationEventType;
import com.hypixel.hytale.protocol.CombatTextEntityUIComponentAnimationEvent;
import com.hypixel.hytale.protocol.CombatTextUpdate;
import com.hypixel.hytale.protocol.ComponentUpdate;
import com.hypixel.hytale.protocol.ComponentUpdateType;
import com.hypixel.hytale.protocol.EntityUIComponent;
import com.hypixel.hytale.protocol.EntityUIType;
import com.hypixel.hytale.protocol.EntityUpdate;
import com.hypixel.hytale.protocol.IntangibleUpdate;
import com.hypixel.hytale.protocol.Model;
import com.hypixel.hytale.protocol.ModelTransform;
import com.hypixel.hytale.protocol.ModelUpdate;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.protocol.MountedUpdate;
import com.hypixel.hytale.protocol.RangeVector2f;
import com.hypixel.hytale.protocol.Rangef;
import com.hypixel.hytale.protocol.TransformUpdate;
import com.hypixel.hytale.protocol.UIComponentsUpdate;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateEntityUIComponents;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.entityui.UIComponentList;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.PositionUtil;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.Arrays;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;

final class CombatWords {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final Color SAY_COLOR = rgb(16777215);
   static final Color THINK_COLOR = rgb(13221798);
   static final float DURATION = 4.5F;
   private static Model helperModel;

   private CombatWords() {
   }

   static Color rgb(int var0) {
      return new Color((byte)(var0 >> 16 & 255), (byte)(var0 >> 8 & 255), (byte)(var0 & 255));
   }

   static CombatTextEntityUIComponentAnimationEvent opacity(float var0, float var1, float var2, float var3) {
      return new CombatTextEntityUIComponentAnimationEvent(CombatTextEntityUIAnimationEventType.Opacity, var0, var1, 1.0F, 1.0F, new Vector2f(0.0F, 0.0F), var2, var3);
   }

   static CombatTextEntityUIComponentAnimationEvent scale(float var0, float var1, float var2, float var3) {
      return new CombatTextEntityUIComponentAnimationEvent(CombatTextEntityUIAnimationEventType.Scale, var0, var1, var2, var3, new Vector2f(0.0F, 0.0F), 1.0F, 1.0F);
   }

   static EntityUIComponent style(boolean var0, float var1) {
      CombatTextEntityUIComponentAnimationEvent[] var2 = var0 ? new CombatTextEntityUIComponentAnimationEvent[]{opacity(0.0F, 0.1F, 0.0F, 1.0F), opacity(0.85F, 1.0F, 1.0F, 0.0F)} : new CombatTextEntityUIComponentAnimationEvent[]{opacity(0.0F, 0.08F, 0.0F, 1.0F), scale(0.0F, 0.08F, 0.9F, 1.0F), opacity(0.85F, 1.0F, 1.0F, 0.0F)};
      return new EntityUIComponent(EntityUIType.CombatText, new Vector2f(0.0F, 0.0F), false, 0, new RangeVector2f(new Rangef(0.0F, 0.0F), new Rangef(0.0F, 0.0F)), 20.0F, 4.5F, 0.0F, var0 ? var1 * 0.85F : var1, var0 ? THINK_COLOR : SAY_COLOR, var2);
   }

   static int[] ids() {
      int var0 = com.hypixel.hytale.server.core.modules.entityui.asset.EntityUIComponent.getAssetMap().getNextIndex();
      return new int[]{var0, var0 + 1};
   }

   static int[] register(PlayerRef var0, float var1) {
      int[] var2 = ids();
      HashMap<Integer, EntityUIComponent> var3 = new HashMap<>();
      var3.put(var2[0], style(false, var1));
      var3.put(var2[1], style(true, var1));
      var0.getPacketHandler().writeNoCache(new UpdateEntityUIComponents(UpdateType.AddOrUpdate, var3));
      return var2;
   }

   static Model helperModel() {
      if (helperModel == null) {
         ModelAsset var0 = (ModelAsset)ModelAsset.getAssetMap().getAsset("Mouse");
         helperModel = var0 == null ? new Model() : com.hypixel.hytale.server.core.asset.type.model.config.Model.createScaledModel(var0, 0.001F).toPacket();
      }

      return helperModel;
   }

   static void spawnHelper(PlayerRef var0, int var1, int var2, Vector3d var3, double var4, int var6) {
      ModelTransform var7 = new ModelTransform();
      var7.position = PositionUtil.toPositionPacket(new Vector3d(var3.x, var3.y + var4, var3.z));
      var7.bodyOrientation = PositionUtil.toDirectionPacket(new Rotation3f(0.0F, 0.0F, 0.0F));
      var7.lookOrientation = PositionUtil.toDirectionPacket(new Rotation3f(0.0F, 0.0F, 0.0F));
      ComponentUpdate[] var8 = new ComponentUpdate[]{new IntangibleUpdate(), new ModelUpdate(helperModel(), 0.001F), new TransformUpdate(var7), new MountedUpdate(var2, new Vector3f(0.0F, (float)var4, 0.0F), (String)null, MovementControllerType.Minecart, (BlockMount)null), new UIComponentsUpdate(new int[]{var6})};
      var0.getPacketHandler().writeNoCache(new EntityUpdates((int[])null, new EntityUpdate[]{new EntityUpdate(var1, (ComponentUpdateType[])null, var8)}));
   }

   static void text(PlayerRef var0, int var1, String var2, Color var3) {
      var0.getPacketHandler().writeNoCache(new EntityUpdates((int[])null, new EntityUpdate[]{new EntityUpdate(var1, (ComponentUpdateType[])null, new ComponentUpdate[]{new CombatTextUpdate(0.0F, var2, var3)})}));
   }

   static void remove(PlayerRef var0, int var1) {
      var0.getPacketHandler().writeNoCache(new EntityUpdates(new int[]{var1}, (EntityUpdate[])null));
   }

   private static void later(World var0, long var1, Runnable var3) {
      HytaleServer.get().getTaskScheduler().schedule(() -> {
         try {
            var0.execute(() -> {
               try {
                  var3.run();
               } catch (Throwable var2) {
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] probe step failed: " + String.valueOf(var2));
               }

            });
         } catch (Throwable var3x) {
         }

      }, var1, TimeUnit.MILLISECONDS);
   }

   static String probe(Store<EntityStore> var0, World var1, PlayerRef var2, Vector3d var3, float var4) {
      AtomicReference<Ref<EntityStore>> var5 = new AtomicReference<>();
      double[] var6 = new double[]{(double)16.0F};
      var0.forEachChunk(Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType()), (var3x, var4x) -> {
         for(int var5x = 0; var5x < var3x.size(); ++var5x) {
            TransformComponent var6x = (TransformComponent)var3x.getComponent(var5x, TransformComponent.getComponentType());
            if (var6x != null && var6x.getPosition().distance(var3) < var6[0]) {
               var6[0] = var6x.getPosition().distance(var3);
               var5.set(var3x.getReferenceTo(var5x));
            }
         }

      });
      var var7 = var5.get();
      if (var7 == null) {
         return "no NPC within 16 blocks";
      } else {
         NetworkId var8 = (NetworkId)var0.getComponent(var7, NetworkId.getComponentType());
         TransformComponent var9 = (TransformComponent)var0.getComponent(var7, TransformComponent.getComponentType());
         if (var8 != null && var9 != null) {
            int var10 = var8.getId();
            double var11 = 1.9;

            try {
               BoundingBox var13 = (BoundingBox)var0.getComponent(var7, BoundingBox.getComponentType());
               if (var13 != null && var13.getBoundingBox() != null) {
                  var11 = var13.getBoundingBox().max.y;
               }
            } catch (Throwable var21) {
            }

            UIComponentList var22 = (UIComponentList)var0.getComponent(var7, UIComponentList.getComponentType());
            int[] var14 = var22 == null ? new int[0] : (int[])var22.getComponentIds().clone();
            int[] var15 = register(var2, var4);
            int var16 = var1.getEntityStore().takeNextNetworkId();
            int var17 = var1.getEntityStore().takeNextNetworkId();
            double var18 = var11 + 0.35;
            Vector3d var20 = var9.getPosition();
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] probe: styles " + var15[0] + "/" + var15[1] + ", size " + var4 + ", NPC " + var10 + " (top " + String.format("%.2f", var11) + ", own UI " + Arrays.toString(var14) + "), helpers " + var16 + "/" + var17);
            spawnHelper(var2, var16, var10, var20, var18, var15[0]);
            later(var1, 150L, () -> text(var2, var16, "1: Morning! Lovely day for it.", SAY_COLOR));
            later(var1, 4800L, () -> remove(var2, var16));
            later(var1, 5000L, () -> {
               TransformComponent var9x = var7.isValid() ? (TransformComponent)var0.getComponent(var7, TransformComponent.getComponentType()) : null;
               spawnHelper(var2, var17, var10, var9x == null ? var20 : var9x.getPosition(), var18, var15[1]);
            });
            later(var1, 5150L, () -> text(var2, var17, "2: Hmm, where did I leave my hammer?", THINK_COLOR));
            later(var1, 9800L, () -> remove(var2, var17));
            later(var1, 10000L, () -> var2.getPacketHandler().writeNoCache(new EntityUpdates((int[])null, new EntityUpdate[]{new EntityUpdate(var10, (ComponentUpdateType[])null, new ComponentUpdate[]{new UIComponentsUpdate(new int[]{var15[0]})})})));
            later(var1, 10150L, () -> text(var2, var10, "3: Hello from the villager itself!", SAY_COLOR));
            later(var1, 15000L, () -> var2.getPacketHandler().writeNoCache(new EntityUpdates((int[])null, new EntityUpdate[]{new EntityUpdate(var10, (ComponentUpdateType[])null, new ComponentUpdate[]{new UIComponentsUpdate(var14)})})));
            return String.format("NPC %.1f blocks away: line 1 now (spoken, on a helper), line 2 in 5 s (thought, on a helper), line 3 in 10 s (spoken, on the NPC itself). Font size %.0f. Walk around it, step back, and note which numbers you saw.", var6[0], var4);
         } else {
            return "that NPC has no network id";
         }
      }
   }
}
