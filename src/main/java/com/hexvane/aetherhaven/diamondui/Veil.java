package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

final class Veil {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final int LAYERS = 4;
   private static boolean checked;
   private static boolean ok;

   private Veil() {
   }

   static String id(int var0) {
      return "AetherWalk_Veil_" + var0;
   }

   static boolean ready() {
      if (!checked) {
         try {
            ok = true;

            for(int var0 = 1; var0 <= 4; ++var0) {
               if (EntityEffect.getAssetMap().getAsset(id(var0)) == null) {
                  ok = false;
               }
            }
         } catch (Throwable var1) {
            ok = false;
         }

         checked = ok;
         if (!ok) {
            ((HytaleLogger.Api)LOG.atWarning()).log("[AetherhavenWalk] the fade overlay effects are not loaded; the zoom out has no fade");
         }
      }

      return ok;
   }

   static void layer(ComponentAccessor<EntityStore> var0, Ref<EntityStore> var1, int var2, boolean var3) {
      try {
         if (var1 == null || !var1.isValid()) {
            return;
         }

         EffectControllerComponent var4 = (EffectControllerComponent)var0.getComponent(var1, EffectControllerComponent.getComponentType());
         if (var4 == null) {
            return;
         }

         if (var3) {
            EntityEffect var5 = (EntityEffect)EntityEffect.getAssetMap().getAsset(id(var2));
            if (var5 != null) {
               var4.addEffect(var1, var5, 1.6F, OverlapBehavior.OVERWRITE, var0);
            }
         } else {
            int var7 = EntityEffect.getAssetMap().getIndex(id(var2));
            if (var7 >= 0) {
               var4.removeEffect(var1, var7, var0);
            }
         }
      } catch (Throwable var6) {
      }

   }

   static void set(ComponentAccessor<EntityStore> var0, Ref<EntityStore> var1, int var2, int var3) {
      for(int var4 = var2 + 1; var4 <= var3; ++var4) {
         layer(var0, var1, var4, true);
      }

      for(int var5 = var2; var5 > var3; --var5) {
         layer(var0, var1, var5, false);
      }

   }
}
