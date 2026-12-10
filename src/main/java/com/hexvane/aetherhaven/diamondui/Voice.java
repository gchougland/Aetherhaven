package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class Voice {
   static final long BREATH_MS = 1200L;
   static final long WAVE_MS = 2500L;
   static final long EMOTE_MS = 2500L;
   private static final Map<Ref<EntityStore>, Slot> SLOTS = new ConcurrentHashMap<>();
   private static int sweep;

   private Voice() {
   }

   static boolean free(Ref<EntityStore> var0, long var1) {
      if (var0 == null) {
         return false;
      } else {
         Slot var3 = (Slot)SLOTS.get(var0);
         return var3 == null || var1 >= var3.until + 1200L;
      }
   }

   static boolean take(Ref<EntityStore> var0, String var1, long var2, long var4) {
      if (!free(var0, var4)) {
         return false;
      } else {
         hold(var0, var1, var2, var4);
         return true;
      }
   }

   static void hold(Ref<EntityStore> var0, String var1, long var2, long var4) {
      if (var0 != null) {
         if ((++sweep & 1023) == 0) {
            SLOTS.entrySet().removeIf((var2x) -> var2x.getKey() == null || !((Ref)var2x.getKey()).isValid() || var4 > ((Slot)var2x.getValue()).until + 60000L);
         }

         Slot var6 = (Slot)SLOTS.computeIfAbsent(var0, (var0x) -> new Slot());
         long var7 = var4 + Math.max(0L, var2);
         if (var7 > var6.until) {
            var6.until = var7;
            var6.what = var1;
         }

      }
   }

   static void clear(Ref<EntityStore> var0) {
      if (var0 != null) {
         SLOTS.remove(var0);
      }

   }

   static String holder(Ref<EntityStore> var0, long var1) {
      Slot var3 = var0 == null ? null : (Slot)SLOTS.get(var0);
      return var3 != null && var1 < var3.until ? var3.what : null;
   }

   static int size() {
      return SLOTS.size();
   }

   private static final class Slot {
      volatile String what;
      volatile long until;
   }
}
