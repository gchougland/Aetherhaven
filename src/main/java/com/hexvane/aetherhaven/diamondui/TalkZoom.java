package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Rotation3fc;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3fc;

final class TalkZoom {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final Map<UUID, Long> TEST = new ConcurrentHashMap<>();
   private final Map<UUID, S> states = new ConcurrentHashMap<>();
   private final Map<String, Boolean> missingWarned = new ConcurrentHashMap<>();

   void tick(Config var1, UUID var2, ArchetypeChunk<EntityStore> var3, int var4, ComponentAccessor<EntityStore> var5, boolean var6, long var7, Vector3d var9, float var10) {
      Long var11 = (Long)TEST.get(var2);
      boolean var12 = var11 != null && var7 < var11;
      if (var11 != null && !var12) {
         TEST.remove(var2);
      }

      boolean var13 = var6 || var12;
      S var14 = (S)this.states.get(var2);
      if (!var13) {
         if (var14 != null) {
            stop(var3, var4, var14);
            if (!var14.restoring && var14.savedHead != null && var1.dialogueCamRestoreLook) {
               HeadRotation var16 = (HeadRotation)var3.getComponent(var4, HeadRotation.getComponentType());
               if (var16 != null) {
                  var14.restoring = true;
                  var14.turning = true;
                  var14.p0 = var16.getRotation().pitch();
                  var14.y0 = var16.getRotation().yaw();
                  var14.p1 = var14.savedHead.pitch();
                  var14.y1 = var14.savedHead.yaw();
                  var14.t0 = var7;
               }
            }

            if (var14.turning && turn(var1, var3, var4, var5, var14, var7)) {
               return;
            }

            this.states.remove(var2);
         }

      } else {
         if (var14 == null || var14.restoring) {
            var14 = new S();
            this.states.put(var2, var14);
            var14.convStart = var7;
            if (var6 && var1.dialogueFaceNpc && var9 != null) {
               faceStart(var1, var2, var3, var4, var5, var14, var9, var10, var7);
            }
         } else if (!var14.turning && var14.aimed && var6 && var1.dialogueFaceNpc && var9 != null
            && (var1.dialogueLockLook || var7 - var14.convStart < 1500L) && var7 - var14.t0 >= 150L && standingStill(var3, var4, var14)) {
            // Only while the player stands still: a turn is sent as a teleport to the server's copy of the player's
            // position, which would tug a walking player back.
            reaim(var1, var2, var3, var4, var5, var14, var9, var10, var7);
         }

         if (!var14.turning || !turn(var1, var3, var4, var5, var14, var7)) {
            if (var14.chain != null) {
               InteractionState var15 = var14.chain.getServerState();
               if (var15 == InteractionState.NotFinished) {
                  return;
               }

               if (var1.debug) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] conversation zoom ended by itself (" + String.valueOf(var15) + "), retrying");
               }

               var14.chain = null;
            }

            if (var14.tries < 3 && var7 - var14.startedAt >= 1500L) {
               ++var14.tries;
               var14.startedAt = var7;
               var14.chain = this.start(var1, var3, var4, var5, var6 && DialogueStyle.wheel(var2));
            }
         }
      }
   }

   /** True when the player has not moved since the previous tick (and remembers where they are now). */
   private static boolean standingStill(ArchetypeChunk<EntityStore> var0, int var1, S var2) {
      TransformComponent var3 = (TransformComponent)var0.getComponent(var1, TransformComponent.getComponentType());
      if (var3 == null) {
         return false;
      }

      Vector3d var4 = var3.getPosition();
      boolean var5 = !Double.isNaN(var2.lastX) && Math.abs(var4.x - var2.lastX) < 0.01 && Math.abs(var4.y - var2.lastY) < 0.01 && Math.abs(var4.z - var2.lastZ) < 0.01;
      var2.lastX = var4.x;
      var2.lastY = var4.y;
      var2.lastZ = var4.z;
      return var5;
   }

   private static void faceStart(Config var0, UUID var1, ArchetypeChunk<EntityStore> var2, int var3, ComponentAccessor<EntityStore> var4, S var5, Vector3d var6, float var7, long var8) {
      try {
         HeadRotation var10 = (HeadRotation)var2.getComponent(var3, HeadRotation.getComponentType());
         TransformComponent var11 = (TransformComponent)var2.getComponent(var3, TransformComponent.getComponentType());
         if (var10 == null || var11 == null) {
            return;
         }

         float[] var12 = aim(var0, var1, var2, var3, var4, var6, var7);
         if (var12 == null) {
            return;
         }

         var5.savedHead = new Rotation3f(var10.getRotation());
         var5.savedBody = new Rotation3f(var11.getRotation());
         var5.turning = true;
         var5.aimed = true;
         var5.p0 = var10.getRotation().pitch();
         var5.y0 = var10.getRotation().yaw();
         var5.p1 = var12[0];
         var5.y1 = var12[1];
         var5.t0 = var8;
      } catch (Throwable var13) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] could not turn the view to the villager: " + String.valueOf(var13));
      }

   }

   /** Turns the view again when the villager or the player has moved enough to push the face off the middle. */
   private static void reaim(Config var0, UUID var1, ArchetypeChunk<EntityStore> var2, int var3, ComponentAccessor<EntityStore> var4, S var5, Vector3d var6, float var7, long var8) {
      try {
         float[] var10 = aim(var0, var1, var2, var3, var4, var6, var7);
         if (var10 == null || TalkFraming.angleBetween(var10[0], var10[1], var5.p1, var5.y1) <= TalkFraming.REAIM_RADIANS) {
            return;
         }

         HeadRotation var11 = (HeadRotation)var2.getComponent(var3, HeadRotation.getComponentType());
         if (var11 == null) {
            return;
         }

         var5.turning = true;
         var5.p0 = var11.getRotation().pitch();
         var5.y0 = var11.getRotation().yaw();
         var5.p1 = var10[0];
         var5.y1 = var10[1];
         var5.t0 = var8;
      } catch (Throwable var12) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] could not keep the view on the villager: " + String.valueOf(var12));
      }

   }

   /**
    * {pitch, yaw} that put the villager's face (feet var5 plus face height var6) in the middle of the screen.
    * With dialogueZoomFirstPerson the zoom forces first person, so the camera is the player's eye and nothing is
    * guessed. Otherwise the server cannot know the player's view (the client never reports it), and the old guess
    * is kept: the third-person camera from the player's model, unless /af cam first said first person.
    */
   private static float[] aim(Config var0, UUID var1, ArchetypeChunk<EntityStore> var2, int var3, ComponentAccessor<EntityStore> var4, Vector3d var5, float var6) {
      TransformComponent var7 = (TransformComponent)var2.getComponent(var3, TransformComponent.getComponentType());
      ModelComponent var8 = (ModelComponent)var2.getComponent(var3, ModelComponent.getComponentType());
      if (var7 == null) {
         return null;
      }

      double var9 = 1.6;
      double var11 = 0.0;
      double var13 = 0.0;
      double var15 = 0.0;
      if (var8 != null && var8.getModel() != null) {
         try {
            var9 = (double)var8.getModel().getEyeHeight(var2.getReferenceTo(var3), var4);
         } catch (Throwable var21) {
            var9 = (double)var8.getModel().getEyeHeight();
         }

         try {
            String var17 = CamWatch.view(var1);
            if (var17 == null) {
               var17 = var0.dialogueCamView;
            }

            Vector3fc var18 = var8.getModel().getCamera() == null ? null : var8.getModel().getCamera().getPositionOffset();
            if (!var0.dialogueZoomFirstPerson && var18 != null && !"first".equals(var17)) {
               var11 = (double)var18.x();
               var13 = (double)var18.y();
               var15 = (double)Math.max(0.0F, var18.z());
            }
         } catch (Throwable var20) {
         }
      }

      Vector3d var19 = var7.getPosition();
      return TalkFraming.aimCameraAt(var19.x, var19.y + var9, var19.z, var11, var13, var15, var5.x, var5.y + (double)var6, var5.z);
   }

   private static boolean turn(Config var0, ArchetypeChunk<EntityStore> var1, int var2, ComponentAccessor<EntityStore> var3, S var4, long var5) {
      double var7 = var0.dialogueFaceMs <= 0L ? (double)1.0F : Math.min((double)1.0F, (double)(var5 - var4.t0) / (double)var0.dialogueFaceMs);
      double var9 = var7 * var7 * ((double)3.0F - (double)2.0F * var7);

      double var11;
      for(var11 = (double)(var4.y1 - var4.y0); var11 > Math.PI; var11 -= (Math.PI * 2D)) {
      }

      while(var11 < -Math.PI) {
         var11 += (Math.PI * 2D);
      }

      float var13 = (float)((double)var4.y0 + var11 * var9);
      float var14 = (float)((double)var4.p0 + (double)(var4.p1 - var4.p0) * var9);

      try {
         TransformComponent var15 = (TransformComponent)var1.getComponent(var2, TransformComponent.getComponentType());
         if (var15 != null) {
            Rotation3f var16 = new Rotation3f(var14, var13, 0.0F);
            Rotation3f var17 = var4.restoring && var7 >= (double)1.0F && var4.savedBody != null ? var4.savedBody : new Rotation3f(0.0F, var13, 0.0F);
            Teleport var18 = Teleport.createForPlayer((Vector3dc)(new Vector3d(var15.getPosition())), (Rotation3fc)var17).setHeadRotation(var16).withoutVelocityReset();
            var3.putComponent(var1.getReferenceTo(var2), Teleport.getComponentType(), var18);
         }
      } catch (Throwable var19) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] could not turn the view: " + String.valueOf(var19));
         var4.turning = false;
         return false;
      }

      if (var7 >= (double)1.0F) {
         var4.turning = false;
         return false;
      } else {
         return true;
      }
   }

   void forget(UUID var1) {
      this.states.remove(var1);
      TEST.remove(var1);
   }

   private InteractionChain start(Config var1, ArchetypeChunk<EntityStore> var2, int var3, ComponentAccessor<EntityStore> var4, boolean var5) {
      String var6 = "AetherWalk_TalkZoom_" + var1.dialogueZoom + (var1.dialogueLockLook ? "_Lock" : "") + (var1.dialogueZoomFirstPerson ? "_FirstPerson" : "");

      try {
         RootInteraction var7 = (RootInteraction)RootInteraction.getAssetMap().getAsset(var6);
         if (var7 == null) {
            if (this.missingWarned.putIfAbsent(var6, true) == null) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] conversation zoom: the interaction " + var6 + " was not loaded, so there is no zoom");
            }

            return null;
         } else {
            InteractionManager var8 = (InteractionManager)var2.getComponent(var3, InteractionModule.get().getInteractionManagerComponent());
            if (var8 == null) {
               return null;
            } else {
               var var9 = var2.getReferenceTo(var3);
               InteractionType var10 = var5 && var1.dialogueWheelZoomBackground ? InteractionType.EntityStatEffect : InteractionType.Ability4;
               InteractionContext var11 = InteractionContext.forInteraction(var8, var9, var10, var4);
               InteractionChain var12 = var8.initChain(var10, var11, var7, true);
               var8.queueExecuteChain(var12);
               if (var1.debug) {
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] conversation zoom started: " + var6 + " as " + String.valueOf(var10) + " (" + String.valueOf(var12 == null ? "no chain" : var12.getServerState()) + ")");
               }

               return var12;
            }
         }
      } catch (Throwable var13) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] conversation zoom could not start: " + String.valueOf(var13));
         return null;
      }
   }

   private static void stop(ArchetypeChunk<EntityStore> var0, int var1, S var2) {
      if (var2.chain != null) {
         try {
            if (var2.chain.getServerState() == InteractionState.NotFinished) {
               InteractionManager var3 = (InteractionManager)var0.getComponent(var1, InteractionModule.get().getInteractionManagerComponent());
               if (var3 != null) {
                  var3.cancelChains(var2.chain);
               }
            }
         } catch (Throwable var4) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] conversation zoom could not end cleanly: " + String.valueOf(var4));
         }

         var2.chain = null;
      }
   }

   private static final class S {
      InteractionChain chain;
      long startedAt;
      int tries;
      boolean turning;
      boolean aimed;
      long convStart;
      double lastX = Double.NaN;
      double lastY;
      double lastZ;
      boolean restoring;
      float p0;
      float y0;
      float p1;
      float y1;
      long t0;
      Rotation3f savedHead;
      Rotation3f savedBody;
   }
}
