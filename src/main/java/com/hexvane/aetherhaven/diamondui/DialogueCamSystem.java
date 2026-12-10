package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.ui.DialoguePage;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Rotation3fc;
import com.hypixel.hytale.protocol.AttachedToType;
import com.hypixel.hytale.protocol.ClientCameraView;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.EasingType;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.PositionDistanceOffsetType;
import com.hypixel.hytale.protocol.PositionType;
import com.hypixel.hytale.protocol.RotationType;
import com.hypixel.hytale.protocol.ServerCameraSettings;
import com.hypixel.hytale.protocol.packets.camera.SetServerCamera;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.modules.camera.CameraKeyframeBuilder;
import com.hypixel.hytale.server.core.modules.camera.CameraSequenceBuilder;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

final class DialogueCamSystem extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final long VEIL_BACK_AT = 260L;
   private static final long VEIL_END = 700L;
   private final Map<UUID, St> states = new ConcurrentHashMap<>();
   final NativeZoom zoom = new NativeZoom();
   final TalkZoom talk = new TalkZoom();
   private boolean warned;
   private boolean fieldFailed;
   private boolean keysWarned;
   private boolean lifeWarned;
   private static final Map<UUID, Long> CAL = new ConcurrentHashMap<>();
   private static final Map<UUID, Integer> CAL_STEP = new ConcurrentHashMap<>();
   private static final long CAL_STEP_MS = 1800L;
   private static final String[] CAL_ORDER = new String[]{null, "A", null, "B", null, "C", null, "D", null};

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(Player.getComponentType(), PlayerRef.getComponentType(), TransformComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();

      try {
         this.run(var6, var2, var3, var4, var5);
      } catch (Throwable var8) {
         if (!this.warned) {
            this.warned = true;
            ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var8)).log("[Aetherfolk] dialogue camera problem (first occurrence shown): " + String.valueOf(var8));
         }
      }

   }

   private Ref<EntityStore> npcOf(DialoguePage var1) {
      if (this.fieldFailed) {
         return null;
      } else {
         try {
            return var1.getNpcRef();
         } catch (Throwable var3) {
            this.fieldFailed = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] dialogue camera: cannot find who the player is talking to (" + String.valueOf(var3) + "); the zoom is off");
            return null;
         }
      }
   }

   private void run(Config var1, int var2, ArchetypeChunk<EntityStore> var3, Store<EntityStore> var4, ComponentAccessor<EntityStore> var5) {
      PlayerRef var6 = (PlayerRef)var3.getComponent(var2, PlayerRef.getComponentType());
      if (var6 != null) {
         UUID var7 = var6.getUuid();
         boolean var8 = Switches.diamond(var7);
         St var9 = (St)this.states.get(var7);
         Player var10 = (Player)var3.getComponent(var2, Player.getComponentType());
         Ref<EntityStore> var11 = null;
         if (var1.dialogueCam && true && var10 != null) {
            CustomUIPage var13 = var10.getPageManager().getCustomPage();
            if (var13 instanceof DialoguePage) {
               DialoguePage var12 = (DialoguePage)var13;
               var11 = this.npcOf(var12);
            }
         }

         if (var10 != null) {
            CustomUIPage var36 = var10.getPageManager().getCustomPage();
            if (var1.dialogueAnim && var8 && var36 instanceof DialoguePage && var36 instanceof CustomUIPage) {
               DialogueAnim.tick(var7, var36, var10.getPageManager());
               DialogueStyle.tick(var7, var10.getPageManager());
            } else {
               DialogueAnim.drop(var7);
            }
         }

         try {
            TransformComponent var37 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
            if (var37 != null) {
               TalkLife.player(var7, var6, var10, var37.getPosition(), var3.getReferenceTo(var2), var4);
            }
         } catch (Throwable var35) {
            if (!this.lifeWarned) {
               this.lifeWarned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] conversation life problem (first occurrence shown): " + String.valueOf(var35));
            }
         }

         if (var10 != null) {
            try {
               DialogueStyle.tick(var7, var10.getPageManager());
               TransformComponent var38 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
               DialogueKeys.tick(var7, var6, var10, var3, var2, var4, var5, var38 == null ? null : var38.getPosition());
            } catch (Throwable var34) {
               if (!this.keysWarned) {
                  this.keysWarned = true;
                  ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] conversation keys problem (first occurrence shown): " + String.valueOf(var34));
               }
            }
         }

         Vector3d var39 = ((TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType())).getPosition();
         NetworkId var40 = null;
         Vector3d var14 = null;
         float var15 = 1.0F;
         float var16 = 1.6F;
         float faceHeight = 1.6F;
         if (var11 != null && var11.isValid()) {
            var40 = (NetworkId)var4.getComponent(var11, NetworkId.getComponentType());
            TransformComponent var17 = (TransformComponent)var4.getComponent(var11, TransformComponent.getComponentType());
            ModelComponent var18 = (ModelComponent)var4.getComponent(var11, ModelComponent.getComponentType());
            if (var17 != null) {
               var14 = var17.getPosition();
            }

            if (var18 != null) {
               try {
                  var15 = var18.getModel().getScale();
               } catch (Throwable var33) {
               }

               try {
                  var16 = var18.getModel().getEyeHeight(var11, var4) * 0.94F;
                  EntityScaleComponent entityScale = (EntityScaleComponent)var4.getComponent(var11, EntityScaleComponent.getComponentType());
                  faceHeight = (float)TalkFraming.faceHeight((double)var18.getModel().getEyeHeight(var11, var4), entityScale == null ? 1.0 : (double)entityScale.getScale());
               } catch (Throwable var32) {
               }
            }
         }

         boolean var41 = var40 != null && var14 != null && Math.hypot(var14.x - var39.x, var14.z - var39.z) <= var1.dialogueCamRange;
         long var42 = System.currentTimeMillis();
         if ("zoom".equals(var1.dialogueCamMode) && var9 == null) {
            this.talk.tick(var1, var7, var3, var2, var5, var41 && var11 != null, var42, var14, faceHeight);
            return;
         }

         if ("native".equals(var1.dialogueCamMode) && var9 == null) {
            this.zoom.tick(var1, var6, var7, var3, var2, var4, var41, var14, var16, var42);
            return;
         }

         if (!var41 && var9 == null && this.calibrate(var1, var6, var7, var3, var2, var42)) {
            return;
         }

         if (!var41) {
            if (var9 != null) {
               if (var9.on && var9.leaveUntil == 0L) {
                  if (var9.sc) {
                     var9.sc = false;
                     if (SpecialCamLink.resume(var7, (float)var1.dialogueCamLerp, var1.dialogueCamOutMs + 600L, 0.6F)) {
                        var9.keepOther = true;
                        var9.leaveUntil = var42 + 50L;
                        return;
                     }
                  }

                  SetServerCamera var20 = CamWatch.foreign(var7);
                  if (var20 != null) {
                     sendPacket(var6, var20);
                     var9.keepOther = true;
                     var9.leaveUntil = var42 + 50L;
                     return;
                  }

                  TransformComponent var21 = var9.npc != null && var9.npc.isValid() ? (TransformComponent)var4.getComponent(var9.npc, TransformComponent.getComponentType()) : null;
                  if (var1.dialogueCamOutMs > 0L && var21 != null && var9.npcNet != 0 && !Float.isNaN(var9.yaw)) {
                     String var22 = CamWatch.exitMode(var7);
                     if (var22 == null) {
                        var22 = var1.dialogueCamOutMode;
                     }

                     if (("sequence".equals(var22) || "cutscene".equals(var22)) && startSequence(var1, var6, var7, var3, var2, var4, var9, var21)) {
                        var9.seq = true;
                        var9.resetSent = false;
                        var9.resetAt = var42 + (long)((double)var1.dialogueCamOutMs * 0.85) + 50L;
                        var9.leaveUntil = var42 + var1.dialogueCamOutMs + var1.dialogueCamInheritMs + 300L;
                        return;
                     }

                     restoreLook(var1, var9, var3, var2, var5);
                     ServerCameraSettings var23 = replica(var1, var7, var3, var2, 0.6F, match(var1), var9);
                     if (var23 != null) {
                        var23.positionLerpSpeed = (float)var1.dialogueCamLerp;
                        var23.rotationLerpSpeed = (float)Math.min((double)1.0F, var1.dialogueCamLerp * (double)1.5F);
                        send(var6, var23);
                        var9.stage2At = var42 + 320L;
                        var9.leaveUntil = var42 + 320L + var1.dialogueCamOutMs;
                        if (var1.dialogueCamVeil && Veil.ready()) {
                           var9.veilT0 = Math.max(var42, var9.leaveUntil - 260L);
                           var9.veilN = 0;
                           var9.resetSent = false;
                           var9.leaveUntil = var9.veilT0 + 700L;
                        }

                        return;
                     }
                  }
               }

               if (var9.leaveUntil != 0L && var42 < var9.leaveUntil) {
                  if (var9.stage2At != 0L && var42 >= var9.stage2At) {
                     var9.stage2At = 0L;
                     ServerCameraSettings var43 = replica(var1, var7, var3, var2, 0.0F, match(var1), var9);
                     if (var43 != null) {
                        var43.positionLerpSpeed = (float)var1.dialogueCamLerp;
                        var43.rotationLerpSpeed = (float)Math.min((double)1.0F, var1.dialogueCamLerp * (double)1.5F);
                        send(var6, var43);
                     }
                  }

                  if (var9.veilT0 != 0L) {
                     long var44 = var42 - var9.veilT0;
                     int var48 = var44 < 0L ? 0 : (var44 < 60L ? 1 : (var44 < 120L ? 2 : (var44 < 180L ? 3 : (var44 < 420L ? 4 : (var44 < 490L ? 3 : (var44 < 560L ? 2 : (var44 < 630L ? 1 : 0)))))));
                     if (var48 != var9.veilN) {
                        Veil.set(var5, var3.getReferenceTo(var2), var9.veilN, var48);
                        var9.veilN = var48;
                     }

                     if (!var9.resetSent && var44 >= 260L) {
                        handBack(var1, var6, var7);
                        var9.resetSent = true;
                     }
                  }

                  if (var9.seq && !var9.resetSent && var42 >= var9.resetAt) {
                     handBack(var1, var6, var7);
                     var9.resetSent = true;
                  }
               } else {
                  if (var9.veilT0 != 0L) {
                     Veil.set(var5, var3.getReferenceTo(var2), 4, 0);
                     var9.veilT0 = 0L;
                     var9.veilN = 0;
                  }

                  if (var9.on && !var9.keepOther && !var9.resetSent) {
                     handBack(var1, var6, var7);
                  }

                  this.states.remove(var7);
               }
            }
         } else {
            if (var9 == null) {
               var9 = new St();
               this.states.put(var7, var9);
            }

            if (var9.leaveUntil != 0L) {
               boolean var45 = !var9.resetSent && !var9.keepOther;
               if (var45) {
                  var9.introAt = 1L;
                  var9.yaw = Float.NaN;
               }

               if (var9.veilT0 != 0L) {
                  Veil.set(var5, var3.getReferenceTo(var2), 4, 0);
                  var9.veilT0 = 0L;
                  var9.veilN = 0;
               }

               var9.seq = false;
               var9.resetSent = false;
               var9.stage2At = 0L;
               var9.leaveUntil = 0L;
               var9.keepOther = false;
               var9.on = var9.introAt == 1L;
               if (!var9.on) {
                  var9.introAt = 0L;
               }
            }

            if (!var9.on && var9.introAt == 0L) {
               saveLook(var9, var3, var2);
               if (!var9.sc && SpecialCamLink.owns(var7)) {
                  SpecialCamLink.suspend(var7);
                  var9.sc = true;
               }

               if (CamWatch.foreign(var7) == null) {
                  ServerCameraSettings var47 = replica(var1, var7, var3, var2, 0.0F, match(var1), var9);
                  if (var47 != null) {
                     var47.positionLerpSpeed = 1.0F;
                     var47.rotationLerpSpeed = 1.0F;
                     send(var6, var47);
                  }
               }

               var9.on = true;
               var9.introAt = var42 + 120L;
               var9.sentAt = var42;
               var9.yaw = Float.NaN;
               return;
            }

            if (var9.introAt > 1L && var42 < var9.introAt) {
               return;
            }

            double var46 = var14.x - var39.x;
            double var49 = var14.z - var39.z;
            double var24 = (double)PhysicsMath.headingFromDirection(var46, var49);
            float var26 = (float)Math.toRadians(var1.dialogueCamPitch);
            float var27 = (float)(var1.dialogueCamDistance * (double)Math.max(0.5F, var15));
            if (Double.isNaN(var9.angle) || var9.npc != var11 || clearance(var24 + Math.toRadians(var9.angle), (double)var27, var14, var39) < 0.8) {
               var9.angle = pickAngle(var24, (double)var27, var14, var39, var1.dialogueCamAngle);
            }

            float var28 = (float)(var24 + Math.toRadians(var9.angle));
            boolean var29 = Float.isNaN(var9.yaw);
            boolean var30 = Float.isNaN(var9.yaw) || (double)Math.abs(wrap(var28 - var9.yaw)) > Math.toRadians((double)2.0F) || Math.abs(var26 - var9.pitch) > 0.02F || Math.abs(var27 - var9.dist) > 0.05F || var9.npc != var11 || var9.on && CamWatch.lastForeign(var7) > var9.sentAt || var9.liftTill != 0L && var42 >= var9.liftTill;
            if (var29 || var30 && var42 - var9.sentAt >= 120L) {
               ServerCameraSettings var31 = base(var1, var40.getId(), var28, var26, var27, var1.dialogueCamHeight + (var29 ? 0.6 : (double)0.0F));
               var31.positionLerpSpeed = (float)var1.dialogueCamLerp;
               var31.rotationLerpSpeed = (float)Math.min((double)1.0F, var1.dialogueCamLerp * (double)1.5F);
               send(var6, var31);
               var9.on = true;
               var9.npcNet = var40.getId();
               var9.npc = var11;
               var9.yaw = var28;
               var9.pitch = var26;
               var9.dist = var27;
               var9.sentAt = var42;
               var9.liftTill = var29 ? var42 + 300L : 0L;
            }
         }
      }

   }

   private static ServerCameraSettings base(Config var0, int var1, float var2, float var3, float var4, double var5) {
      ServerCameraSettings var7 = new ServerCameraSettings();
      var7.isFirstPerson = false;
      var7.distance = var4;
      var7.eyeOffset = true;
      var7.attachedToType = AttachedToType.EntityId;
      var7.attachedToEntityId = var1;
      var7.positionType = PositionType.AttachedToPlusOffset;
      var7.positionDistanceOffsetType = PositionDistanceOffsetType.DistanceOffsetRaycast;
      var7.positionOffset = new Position((double)0.0F, var5, (double)0.0F);
      var7.rotationType = RotationType.Custom;
      var7.rotation = new Direction(var2, var3, 0.0F);
      var7.allowPitchControls = false;
      return var7;
   }

   static void gone(UUID var0) {
      if (var0 != null) {
         CAL.remove(var0);
         CAL_STEP.remove(var0);
      }
   }

   static void startCalibration(UUID var0) {
      CAL.put(var0, System.currentTimeMillis());
      CAL_STEP.remove(var0);
   }

   static String match(Config var0) {
      String var1 = CamWatch.match();
      return var1 != null ? var1 : var0.dialogueCamMatch;
   }

   private boolean calibrate(Config var1, PlayerRef var2, UUID var3, ArchetypeChunk<EntityStore> var4, int var5, long var6) {
      Long var8 = (Long)CAL.get(var3);
      if (var8 == null) {
         return false;
      } else {
         int var9 = (int)((var6 - var8) / 1800L);
         Integer var10 = (Integer)CAL_STEP.get(var3);
         if (var10 != null && var10 == var9) {
            return true;
         } else {
            CAL_STEP.put(var3, var9);
            if (var9 >= CAL_ORDER.length) {
               CAL.remove(var3);
               CAL_STEP.remove(var3);
               sendPacket(var2, new SetServerCamera(ClientCameraView.Custom, false, (ServerCameraSettings)null));
               tell(var2, "Done. Type /af cam a, b, c or d for the copy that did not move at all (now using " + match(var1) + ").");
               return true;
            } else {
               String var11 = CAL_ORDER[var9];
               if (var11 == null) {
                  sendPacket(var2, new SetServerCamera(ClientCameraView.Custom, false, (ServerCameraSettings)null));
                  if (var9 == 0) {
                     tell(var2, "Calibrating: stand still and don't move the mouse. The game's camera and four copies take turns.");
                  }
               } else {
                  ServerCameraSettings var12 = replica(var1, var3, var4, var5, 0.0F, var11, (St)null);
                  if (var12 != null) {
                     var12.positionLerpSpeed = 1.0F;
                     var12.rotationLerpSpeed = 1.0F;
                     SetServerCamera var13 = new SetServerCamera(ClientCameraView.Custom, false, var12);
                     sendPacket(var2, var13);
                  }

                  tell(var2, "Copy " + var11 + " (/af cam " + var11.toLowerCase() + ")");
               }

               return true;
            }
         }
      }
   }

   private static void tell(PlayerRef var0, String var1) {
      try {
         var0.sendMessage(Message.raw("[Aetherfolk] " + var1));
      } catch (Throwable var3) {
      }

   }

   private static void saveLook(St var0, ArchetypeChunk<EntityStore> var1, int var2) {
      try {
         HeadRotation var3 = (HeadRotation)var1.getComponent(var2, HeadRotation.getComponentType());
         TransformComponent var4 = (TransformComponent)var1.getComponent(var2, TransformComponent.getComponentType());
         var0.look = var3 == null ? null : new Rotation3f(var3.getRotation());
         var0.body = var4 == null ? null : new Rotation3f(var4.getRotation());
      } catch (Throwable var5) {
         var0.look = null;
         var0.body = null;
      }

   }

   private static void restoreLook(Config var0, St var1, ArchetypeChunk<EntityStore> var2, int var3, ComponentAccessor<EntityStore> var4) {
      if (var0.dialogueCamRestoreLook && var1.look != null) {
         try {
            HeadRotation var5 = (HeadRotation)var2.getComponent(var3, HeadRotation.getComponentType());
            TransformComponent var6 = (TransformComponent)var2.getComponent(var3, TransformComponent.getComponentType());
            if (var5 != null && var6 != null) {
               double var7 = (double)Math.abs(wrap(var5.getRotation().yaw() - var1.look.yaw()));
               double var9 = (double)Math.abs(var5.getRotation().pitch() - var1.look.pitch());
               if (var7 > Math.toRadians((double)3.0F) || var9 > Math.toRadians((double)3.0F)) {
                  Rotation3f var11 = var1.body != null ? var1.body : new Rotation3f(var6.getRotation());
                  Teleport var12 = Teleport.createForPlayer((Vector3dc)(new Vector3d(var6.getPosition())), (Rotation3fc)var11).setHeadRotation(var1.look).withoutVelocityReset();
                  var4.putComponent(var2.getReferenceTo(var3), Teleport.getComponentType(), var12);
                  ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] dialogue camera: your look had turned %.0f deg (pitch %.0f) during the conversation; put back", Math.toDegrees(var7), Math.toDegrees(var9));
               }
            }
         } catch (Throwable var13) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] dialogue camera: could not put the look direction back: " + String.valueOf(var13));
         }
      }

   }

   static ServerCameraSettings replica(Config var0, UUID var1, ArchetypeChunk<EntityStore> var2, int var3, float var4, String var5, St var6) {
      try {
         HeadRotation var7 = (HeadRotation)var2.getComponent(var3, HeadRotation.getComponentType());
         if (var7 == null) {
            return null;
         } else {
            double var8 = var6 != null && var6.look != null ? (double)var6.look.yaw() : (double)var7.getRotation().yaw();
            double var10 = (double)1.0F;
            double var12 = 0.4;
            double var14 = (double)3.0F;

            try {
               ModelComponent var16 = (ModelComponent)var2.getComponent(var3, ModelComponent.getComponentType());
               Vector3fc var17 = var16.getModel().getCamera().getPositionOffset();
               var10 = (double)var17.x();
               var12 = (double)var17.y();
               var14 = (double)Math.max(0.5F, var17.z());
            } catch (Throwable var22) {
            }

            String var24 = CamWatch.view(var1);
            if (var24 == null) {
               var24 = var0.dialogueCamView;
            }

            ServerCameraSettings var25 = new ServerCameraSettings();
            var25.eyeOffset = true;
            var25.allowPitchControls = true;
            var25.displayReticle = true;
            if ("first".equals(var24)) {
               var25.isFirstPerson = true;
               var25.distance = 0.0F;
               var25.positionOffset = new Position((double)0.0F, (double)0.0F, (double)0.0F);
            } else {
               var25.isFirstPerson = false;
               var25.distance = (float)var14;
               var25.positionDistanceOffsetType = PositionDistanceOffsetType.DistanceOffsetRaycast;
               double var18 = var12 + (double)var4;
               switch (var5 == null ? "A" : var5) {
                  case "B" -> var25.positionOffset = new Position(-var10, var18, (double)0.0F);
                  case "C" -> var25.positionOffset = new Position(Math.cos(var8) * var10, var18, -Math.sin(var8) * var10);
                  case "D" -> var25.positionOffset = new Position(-Math.cos(var8) * var10, var18, Math.sin(var8) * var10);
                  default -> var25.positionOffset = new Position(var10, var18, (double)0.0F);
               }
            }

            return var25;
         }
      } catch (Throwable var23) {
         return null;
      }
   }

   private static ServerCameraSettings exitCamera(Config var0, UUID var1, ArchetypeChunk<EntityStore> var2, int var3, float var4) {
      try {
         HeadRotation var5 = (HeadRotation)var2.getComponent(var3, HeadRotation.getComponentType());
         if (var5 == null) {
            return null;
         } else {
            double var6 = (double)var5.getRotation().yaw();
            double var8 = (double)1.0F;
            double var10 = 0.4;
            double var12 = (double)3.0F;

            try {
               ModelComponent var14 = (ModelComponent)var2.getComponent(var3, ModelComponent.getComponentType());
               Vector3fc var15 = var14.getModel().getCamera().getPositionOffset();
               var8 = (double)var15.x();
               var10 = (double)var15.y();
               var12 = (double)Math.max(0.5F, var15.z());
            } catch (Throwable var16) {
            }

            String var18 = CamWatch.view(var1);
            if (var18 == null) {
               var18 = var0.dialogueCamView;
            }

            ServerCameraSettings var19 = new ServerCameraSettings();
            var19.eyeOffset = true;
            var19.allowPitchControls = true;
            if ("first".equals(var18)) {
               var19.isFirstPerson = true;
               var19.distance = 0.0F;
               var19.positionOffset = new Position((double)0.0F, (double)0.0F, (double)0.0F);
            } else {
               var19.isFirstPerson = false;
               var19.distance = (float)var12;
               var19.positionDistanceOffsetType = PositionDistanceOffsetType.DistanceOffsetRaycast;
               var19.positionOffset = new Position(Math.cos(var6) * var8, var10 + (double)var4, -Math.sin(var6) * var8);
            }

            return var19;
         }
      } catch (Throwable var17) {
         return null;
      }
   }

   static void handBack(Config var0, PlayerRef var1, UUID var2) {
      String var3 = CamWatch.view(var2);
      if (var3 == null && !"auto".equals(var0.dialogueCamView)) {
         var3 = var0.dialogueCamView;
      }

      ClientCameraView var4 = "first".equals(var3) ? ClientCameraView.FirstPerson : ClientCameraView.Custom;
      sendPacket(var1, new SetServerCamera(var4, false, (ServerCameraSettings)null));
   }

   private static boolean startSequence(Config var0, PlayerRef var1, UUID var2, ArchetypeChunk<EntityStore> var3, int var4, Store<EntityStore> var5, St var6, TransformComponent var7) {
      try {
         HeadRotation var8 = (HeadRotation)var3.getComponent(var4, HeadRotation.getComponentType());
         TransformComponent var9 = (TransformComponent)var3.getComponent(var4, TransformComponent.getComponentType());
         if (var8 != null && var9 != null) {
            Vector3d var10 = var7.getPosition();
            float var11 = 1.6F;

            try {
               ModelComponent var12 = (ModelComponent)var5.getComponent(var6.npc, ModelComponent.getComponentType());
               if (var12 != null) {
                  var11 = var12.getModel().getEyeHeight();
               }
            } catch (Throwable var74) {
            }

            double var76 = var10.x;
            double var14 = var10.y + (double)var11 + var0.dialogueCamHeight;
            double var16 = var10.z;
            double var18 = Math.cos((double)var6.pitch);
            Vector3d var20 = new Vector3d(var76 + Math.sin((double)var6.yaw) * var18 * (double)var6.dist, var14 - Math.sin((double)var6.pitch) * (double)var6.dist, var16 + Math.cos((double)var6.yaw) * var18 * (double)var6.dist);
            Vector3d var21 = new Vector3d(var76, var14, var16);
            double var22 = (double)var8.getRotation().yaw();
            double var24 = (double)var8.getRotation().pitch();
            double var26 = (double)1.0F;
            double var28 = 0.4;
            double var30 = (double)3.0F;
            double var32 = 1.6;

            try {
               ModelComponent var34 = (ModelComponent)var3.getComponent(var4, ModelComponent.getComponentType());
               var32 = (double)var34.getModel().getEyeHeight();
               Vector3fc var35 = var34.getModel().getCamera().getPositionOffset();
               var26 = (double)var35.x();
               var28 = (double)var35.y();
               var30 = (double)Math.max(0.5F, var35.z());
            } catch (Throwable var73) {
            }

            String var77 = CamWatch.view(var2);
            if (var77 == null) {
               var77 = var0.dialogueCamView;
            }

            Vector3d var78 = var9.getPosition();
            double var36 = -Math.sin(var22) * Math.cos(var24);
            double var38 = Math.sin(var24);
            double var40 = -Math.cos(var22) * Math.cos(var24);
            double var42 = var78.x;
            double var44 = var78.y + var32;
            double var46 = var78.z;
            Vector3d var48;
            if ("first".equals(var77)) {
               var48 = new Vector3d(var42, var44, var46);
            } else {
               var48 = new Vector3d(var42 + Math.cos(var22) * var26 - var36 * var30, var44 + var28 - var38 * var30, var46 - Math.sin(var22) * var26 - var40 * var30);
            }

            Vector3d var49 = new Vector3d(var48.x + var36 * (double)8.0F, var48.y + var38 * (double)8.0F, var48.z + var40 * (double)8.0F);
            float var50 = Math.max(0.15F, (float)var0.dialogueCamOutMs / 1000.0F);
            CameraSequenceBuilder var51 = (new CameraSequenceBuilder()).addFlag((byte)4);
            var51.keyframeLookingAt(var20, var21, 0.05F, EasingType.Linear);
            double var52 = Math.hypot(var20.x - var78.x, var20.z - var78.z);
            double var54 = Math.hypot(var48.x - var78.x, var48.z - var78.z);
            double var56 = Math.atan2(var20.x - var78.x, var20.z - var78.z);
            double var58 = Math.atan2(var48.x - var78.x, var48.z - var78.z);

            double var60;
            for(var60 = var58 - var56; var60 > Math.PI; var60 -= (Math.PI * 2D)) {
            }

            while(var60 < -Math.PI) {
               var60 += (Math.PI * 2D);
            }

            for(int var62 = 1; var62 <= 12; ++var62) {
               double var63 = (double)var62 / (double)12.0F;
               double var65 = var63 * var63 * ((double)3.0F - (double)2.0F * var63);
               double var67 = var56 + var60 * var65;
               double var69 = var52 + (var54 - var52) * var65;
               if (var62 < 12 && var69 < 1.3) {
                  var69 = 1.3;
               }

               Vector3d var71 = var62 == 12 ? var48 : new Vector3d(var78.x + Math.sin(var67) * var69, var20.y + (var48.y - var20.y) * var65, var78.z + Math.cos(var67) * var69);
               Vector3d var72 = new Vector3d(var21.x + (var49.x - var21.x) * var65, var21.y + (var49.y - var21.y) * var65, var21.z + (var49.z - var21.z) * var65);
               var51.keyframeLookingAt(var71, var72, var50 / 12.0F, EasingType.Linear);
            }

            if (var0.dialogueCamInheritMs > 0L) {
               var51.keyframe(new CameraKeyframeBuilder((float)var0.dialogueCamInheritMs / 1000.0F, EasingType.CubicInOut));
            }

            var51.sendTo(var1);
            return true;
         } else {
            return false;
         }
      } catch (Throwable var75) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] dialogue camera: the cutscene zoom out could not start (" + String.valueOf(var75) + "); using the other way");
         return false;
      }
   }

   private static void sendPacket(PlayerRef var0, SetServerCamera var1) {
      try {
         SetServerCamera var2 = new SetServerCamera(var1);
         CamWatch.mine(var2);
         var0.getPacketHandler().writeNoCache(var2);
      } catch (Throwable var3) {
      }

   }

   private static double clearance(double var0, double var2, Vector3d var4, Vector3d var5) {
      return Math.hypot(var4.x + Math.sin(var0) * var2 - var5.x, var4.z + Math.cos(var0) * var2 - var5.z);
   }

   private static double pickAngle(double var0, double var2, Vector3d var4, Vector3d var5, double var6) {
      double var8 = var6 < (double)0.0F ? (double)-1.0F : (double)1.0F;
      double[] var10 = new double[]{Math.abs(var6), (double)22.0F, (double)30.0F, (double)38.0F, (double)46.0F, (double)54.0F};
      double var11 = var6;
      double var13 = (double)-1.0F;

      for(double var18 : var10) {
         for(int var20 = 0; var20 < 2; ++var20) {
            double var21 = (var20 == 0 ? var8 : -var8) * var18;
            double var23 = clearance(var0 + Math.toRadians(var21), var2, var4, var5);
            if (var23 >= (double)1.25F) {
               return var21;
            }

            if (var23 > var13) {
               var13 = var23;
               var11 = var21;
            }
         }
      }

      return var11;
   }

   private static float wrap(float var0) {
      while((double)var0 > Math.PI) {
         var0 -= ((float)Math.PI * 2F);
      }

      while((double)var0 < -Math.PI) {
         var0 += ((float)Math.PI * 2F);
      }

      return var0;
   }

   static void send(PlayerRef var0, ServerCameraSettings var1) {
      try {
         SetServerCamera var2 = var1 == null ? new SetServerCamera(ClientCameraView.Custom, false, (ServerCameraSettings)null) : new SetServerCamera(ClientCameraView.Custom, true, var1);
         CamWatch.mine(var2);
         var0.getPacketHandler().writeNoCache(var2);
      } catch (Throwable var3) {
      }

   }

   private static final class St {
      Ref<EntityStore> npc;
      float yaw = Float.NaN;
      float pitch;
      float dist;
      long sentAt;
      boolean on;
      long leaveUntil;
      int npcNet;
      boolean keepOther;
      boolean seq;
      boolean resetSent;
      long stage2At;
      long liftTill;
      boolean sc;
      long resetAt;
      long veilT0;
      int veilN;
      double angle = Double.NaN;
      long introAt;
      Rotation3f look;
      Rotation3f body;
   }
}
