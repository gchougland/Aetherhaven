package com.hexvane.aetherhaven.diamondui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class Pause {
   private static final Map<Ref<EntityStore>, Long> UNTIL = new ConcurrentHashMap<>();

   private Pause() {
   }

   static void start(Ref<EntityStore> var0, long var1) {
      UNTIL.put(var0, var1);
   }

   static boolean active(Ref<EntityStore> var0, long var1) {
      Long var3 = (Long)UNTIL.get(var0);
      if (var3 == null) {
         return false;
      } else if (var1 >= var3) {
         UNTIL.remove(var0);
         return false;
      } else {
         return true;
      }
   }

   static void cancel(Ref<EntityStore> var0) {
      UNTIL.remove(var0);
   }

   static void sweep() {
      UNTIL.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
   }
}
