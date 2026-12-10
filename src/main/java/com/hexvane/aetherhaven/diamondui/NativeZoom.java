package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.camera.CameraSettings;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

final class NativeZoom {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String HOLD_KEY = "aetherwalk.specialcam.hold";
   private final Map<UUID, Z> zooms = new ConcurrentHashMap<>();
   private static volatile Field cameraField;
   private boolean warnedLink;
   private Boolean specialCam;

   void tick(Config var1, PlayerRef var2, UUID var3, ArchetypeChunk<EntityStore> var4, int var5, Store<EntityStore> var6, boolean var7, Vector3d var8, float var9, long var10) {
      Z var12 = (Z)this.zooms.get(var3);
      if (var7 && var8 != null) {
         if (var12 == null) {
            var12 = this.start(var1, var3, var4, var5, var8, var9);
            if (var12 == null) {
               return;
            }

            var12.last = var10;
            this.zooms.put(var3, var12);
         } else if (var12.dir == -1) {
            var12.dir = 1;
         }
      } else if (var12 != null && var12.dir != -1) {
         var12.dir = -1;
         var12.last = var10;
      }

      if (var12 != null && var12.dir != 0) {
         long var13 = Math.max(16L, var1.dialogueCamStepMs);
         if (var10 - var12.last >= var13) {
            long var15 = Math.max(1L, var12.dir > 0 ? var1.dialogueCamInMs : var1.dialogueCamOutMs);
            var12.p = Math.max((double)0.0F, Math.min((double)1.0F, var12.p + (double)var12.dir * (double)(var10 - var12.last) / (double)var15));
            var12.last = var10;
            var var17 = var4.getReferenceTo(var5);
            if (var12.dir < 0 && var12.p <= (double)0.0F) {
               send(var6, var17, var12, var12.x0, var12.y0, var12.z0, true);
               this.zooms.remove(var3);
               if (var12.held) {
                  ((EntityStore)var6.getExternalData()).getWorld().execute(() -> hold(var3, false));
               }

            } else {
               if (var12.dir > 0 && var12.p >= (double)1.0F) {
                  var12.dir = 0;
               }

               double var18 = var12.p * var12.p * ((double)3.0F - (double)2.0F * var12.p);
               float var20 = (float)((double)var12.z0 + (double)(var12.zt - var12.z0) * var18);
               float var21;
               if (var12.zt < 0.0F && var12.z0 > 0.0F) {
                  double var22 = var20 >= 0.0F ? (double)0.0F : Math.min((double)1.0F, (double)(var20 / var12.zt));
                  var21 = (float)((double)var12.x0 + (double)(var12.xt - var12.x0) * var22);
               } else {
                  var21 = (float)((double)var12.x0 + (double)(var12.xt - var12.x0) * var18);
               }

               float var24 = (float)((double)var12.y0 + (double)(var12.yt - var12.y0) * var18);
               send(var6, var17, var12, var21, var24, var20, false);
            }
         }
      }
   }

   void forget(UUID var1) {
      Z var2 = (Z)this.zooms.remove(var1);
      if (var2 != null && var2.held) {
         hold(var1, false);
      }

   }

   private Z start(Config var1, UUID var2, ArchetypeChunk<EntityStore> var3, int var4, Vector3d var5, float var6) {
      if (CamWatch.foreign(var2) != null) {
         return null;
      } else {
         ModelComponent var7 = (ModelComponent)var3.getComponent(var4, ModelComponent.getComponentType());
         HeadRotation var8 = (HeadRotation)var3.getComponent(var4, HeadRotation.getComponentType());
         TransformComponent var9 = (TransformComponent)var3.getComponent(var4, TransformComponent.getComponentType());
         if (var7 != null && var7.getModel() != null && var7.getModel().getCamera() != null && var8 != null && var9 != null) {
            Vector3fc var10 = var7.getModel().getCamera().getPositionOffset();
            if (var10 == null) {
               return null;
            } else {
               Z var11 = new Z();
               if (this.specialCamInstalled()) {
                  if (!hold(var2, true)) {
                     if (!this.warnedLink) {
                        this.warnedLink = true;
                        ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] SpecialCam is installed but AetherWalkSpecialCamLink is not, so the conversation zoom is off (both would move the same camera). Add AetherWalkSpecialCamLink.jar to turn it on.");
                     }

                     return null;
                  }

                  var11.held = true;
               }

               var11.x0 = var10.x();
               var11.y0 = var10.y();
               var11.z0 = var10.z();
               float var12 = var8.getRotation().yaw();
               float var13 = var8.getRotation().pitch();
               double var14 = -Math.sin((double)var12) * Math.cos((double)var13);
               double var16 = Math.sin((double)var13);
               double var18 = -Math.cos((double)var12) * Math.cos((double)var13);
               float var20 = 1.6F;

               try {
                  var20 = var7.getModel().getEyeHeight();
               } catch (Throwable var32) {
               }

               Vector3d var21 = var9.getPosition();
               double var22 = var5.x - var21.x;
               double var24 = var5.y + (double)var6 + var1.dialogueCamHeight - (var21.y + (double)var20);
               double var26 = var5.z - var21.z;
               double var28 = var22 * var14 + var24 * var16 + var26 * var18;
               double var30 = Math.max(0.8, var1.dialogueCamDistance);
               var11.zt = (float)Math.max((double)-6.0F, Math.min((double)0.0F, -(var28 - var30)));
               if (var11.zt > -0.4F && var28 > var30 * (double)0.5F) {
                  var11.zt = -0.4F;
               }

               var11.xt = 0.0F;
               var11.yt = 0.0F;
               var11.dir = 1;
               return var11;
            }
         } else {
            return null;
         }
      }
   }

   private boolean specialCamInstalled() {
      if (this.specialCam == null) {
         try {
            this.specialCam = PluginManager.get().getPlugin(new PluginIdentifier("SpecialCam", "SpecialCam")) != null;
         } catch (Throwable var2) {
            this.specialCam = false;
         }
      }

      return this.specialCam;
   }

   private static boolean hold(UUID var0, boolean var1) {
      try {
         Object var2 = System.getProperties().get("aetherwalk.specialcam.hold");
         if (var2 instanceof BiFunction<?, ?, ?> var3x) {
            // Published by the SpecialCam mod as a (player UUID, hold) -> Boolean function in a system property.
            @SuppressWarnings("unchecked")
            BiFunction<UUID, Boolean, ?> var3 = (BiFunction<UUID, Boolean, ?>)var3x;
            Object var4 = var3.apply(var0, var1);
            return Boolean.TRUE.equals(var4);
         }
      } catch (Throwable var5) {
         ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] SpecialCam link failed: " + String.valueOf(var5));
      }

      return false;
   }

   private static void send(Store<EntityStore> var0, Ref<EntityStore> var1, Z var2, float var3, float var4, float var5, boolean var6) {
      if (var6 || Float.isNaN(var2.sx) || !(Math.abs(var3 - var2.sx) < 0.01F) || !(Math.abs(var4 - var2.sy) < 0.01F) || !(Math.abs(var5 - var2.sz) < 0.01F)) {
         var2.sx = var3;
         var2.sy = var4;
         var2.sz = var5;
         World var7 = ((EntityStore)var0.getExternalData()).getWorld();
         var7.execute(() -> {
            try {
               if (!var1.isValid()) {
                  return;
               }

               ModelComponent var5x = (ModelComponent)var0.getComponent(var1, ModelComponent.getComponentType());
               if (var5x == null || var5x.getModel() == null || var5x.getModel().getCamera() == null) {
                  return;
               }

               Model var6x = var5x.getModel();
               Model var7x = new Model(var6x);
               Field var8 = cameraField;
               if (var8 == null) {
                  var8 = Model.class.getDeclaredField("camera");
                  var8.setAccessible(true);
                  cameraField = var8;
               }

               CameraSettings var9 = var6x.getCamera();
               var8.set(var7x, new CameraSettings(new Vector3f(var3, var4, var5), var9.getYaw(), var9.getPitch()));
               PlayerSkinComponent var10 = (PlayerSkinComponent)var0.getComponent(var1, PlayerSkinComponent.getComponentType());
               if (var10 != null) {
                  var10.setNetworkOutdated();
               }

               var0.putComponent(var1, ModelComponent.getComponentType(), new ModelComponent(var7x));
            } catch (Throwable var11) {
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] conversation zoom could not move the camera: " + String.valueOf(var11));
            }

         });
      }
   }

   private static final class Z {
      float x0;
      float y0;
      float z0;
      float xt;
      float yt;
      float zt;
      double p;
      int dir;
      long last;
      float sx = Float.NaN;
      float sy;
      float sz;
      boolean held;
   }
}
