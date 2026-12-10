package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class LookFocus {
   private static final Map<Ref<EntityStore>, Focus> BY_NPC = new ConcurrentHashMap<>();

   private LookFocus() {
   }

   static void set(Ref<EntityStore> var0, Ref<EntityStore> var1, long var2) {
      if (var0 != null && var1 != null) {
         BY_NPC.put(var0, new Focus(var1, var2));
         if (BY_NPC.size() > 512) {
            long var4 = System.currentTimeMillis();
            BY_NPC.entrySet().removeIf((var2x) -> ((Focus)var2x.getValue()).until() < var4 || !((Ref)var2x.getKey()).isValid());
         }

      }
   }

   static Ref<EntityStore> of(Ref<EntityStore> var0, long var1) {
      Focus var3 = var0 == null ? null : (Focus)BY_NPC.get(var0);
      if (var3 == null) {
         return null;
      } else if (var1 <= var3.until() && var3.player().isValid()) {
         return var3.player();
      } else {
         BY_NPC.remove(var0, var3);
         return null;
      }
   }

   static long until(Ref<EntityStore> var0) {
      Focus var1 = var0 == null ? null : (Focus)BY_NPC.get(var0);
      return var1 == null ? 0L : var1.until();
   }

   static void clearForTests() {
      BY_NPC.clear();
   }

   private static record Focus(Ref<EntityStore> player, long until) {
   }
}
