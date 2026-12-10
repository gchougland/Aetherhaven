package com.hexvane.aetherhaven.diamondui;

import java.util.List;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EntitySection;
import com.hypixel.hytale.server.core.universe.world.events.ecs.ChunkSaveEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.sun.management.ThreadMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

final class LagProbe {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final long WATCH_MS = 120000L;
   static volatile boolean watching;
   private static volatile World world;
   private static volatile UUID asker;
   private static long startedAt;
   private static final Map<Long, long[]> SAVES = new ConcurrentHashMap<>();
   private static final Map<String, long[]> CROSS = new ConcurrentHashMap<>();
   private static final Map<Long, long[]> CROSS_AT = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, Long> LAST_SECTION = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, double[]> BY_NPC = new ConcurrentHashMap<>();
   private static final Map<Ref<EntityStore>, String> NPC_TYPE = new ConcurrentHashMap<>();
   private static Map<Long, Long> allocStart;
   private static Map<Long, String> threadNames;
   private static Map<String, long[]> gcStart;
   private static Object jfr;

   private LagProbe() {
   }

   static long colKey(int var0, int var1) {
      return (long)var0 << 32 | (long)var1 & 4294967295L;
   }

   static synchronized boolean start(World var0, PlayerRef var1) {
      if (watching) {
         return false;
      } else {
         SAVES.clear();
         CROSS.clear();
         CROSS_AT.clear();
         LAST_SECTION.clear();
         BY_NPC.clear();
         NPC_TYPE.clear();
         world = var0;
         asker = var1 == null ? null : var1.getUuid();
         startedAt = System.currentTimeMillis();
         allocStart = threadAlloc();
         gcStart = gc();

         try {
            jfr = LagJfr.start();
         } catch (Throwable var3) {
            jfr = null;
         }

         watching = true;
         Thread var2 = new Thread(() -> {
            try {
               Thread.sleep(120000L);
            } catch (InterruptedException var1x) {
            }

            finish();
         }, "Aetherfolk-lag-watch");
         var2.setDaemon(true);
         var2.start();
         return true;
      }
   }

   private static void finish() {
      watching = false;
      StringBuilder var0 = new StringBuilder();
      StringBuilder var1 = new StringBuilder();

      try {
         report(var0, var1);
      } catch (Throwable var6) {
         var0.append("report failed: ").append(var6);
         var1.append("[Aetherfolk] The lag report failed: ").append(var6).append(" (more in the server log)");
         ((HytaleLogger.Api)((HytaleLogger.Api)LOG.atWarning()).withCause(var6)).log("[Aetherfolk] lag watch report failed");
      }

      ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] LAG WATCH REPORT\n" + String.valueOf(var0));
      LAST_SECTION.clear();
      BY_NPC.clear();
      NPC_TYPE.clear();
      UUID var2 = asker;
      if (var2 != null) {
         PlayerRef var3 = Universe.get().getPlayer(var2);
         if (var3 != null) {
            try {
               var3.sendMessage(Message.raw(var1.toString()));
            } catch (Throwable var5) {
            }
         }
      }

   }

   private static void report(StringBuilder var0, StringBuilder var1) {
      double var2 = Math.max(0.1, (double)(System.currentTimeMillis() - startedAt) / (double)60000.0F);
      World var4 = world;
      String var5 = var4 == null ? "?" : var4.getName();
      long var6 = 0L;
      long var8 = 0L;
      ArrayList<Map.Entry<Long, long[]>> var10 = new ArrayList<>(SAVES.entrySet());

      for(var var12 : var10) {
         var6 += ((long[])var12.getValue())[0];
         var8 += ((long[])var12.getValue())[1];
      }

      var10.sort((var0x, var1x) -> Long.compare(((long[])var1x.getValue())[1], ((long[])var0x.getValue())[1]));
      var0.append("World '").append(var5).append("', ").append(String.format("%.1f", var2)).append(" min.\n");
      var0.append("CHUNK SAVES: ").append(var6).append(" column saves, ").append(var8).append(" entity copies (each save copies every entity in the column) = ").append(Math.round((double)var8 / var2)).append(" per minute\n");
      var0.append("  columns by entity copies (block x, z of the corner: saves, copies, most entities at once, why: blocks / block entities / entities moved):\n");

      for(int var32 = 0; var32 < Math.min(12, var10.size()); ++var32) {
         long var34 = (Long)var10.get(var32).getKey();
         long[] var14 = (long[])var10.get(var32).getValue();
         var0.append("    ").append((int)(var34 >> 32) * 32).append(", ").append((int)var34 * 32).append(": ").append(var14[0]).append(" saves, ").append(var14[1]).append(" copies, up to ").append(var14[5]).append(" entities, why ").append(var14[2]).append(" / ").append(var14[3]).append(" / ").append(var14[4]).append("\n");
      }

      long var33 = 0L;
      long var13 = 0L;
      ArrayList<Map.Entry<String, long[]>> var15 = new ArrayList<>(CROSS.entrySet());

      for(var var17 : var15) {
         var33 += ((long[])var17.getValue())[0];
         var13 += ((long[])var17.getValue())[1];
      }

      var15.sort((var0x, var1x) -> Long.compare(((long[])var1x.getValue())[0], ((long[])var0x.getValue())[0]));
      var0.append("NPC SECTION CHANGES (each marks two sections' entities for saving): ").append(var33).append(", of them up/down ").append(var13).append("\n  by NPC type (changes, of them up/down):\n");

      for(int var35 = 0; var35 < Math.min(12, var15.size()); ++var35) {
         var0.append("    ").append((String)var15.get(var35).getKey()).append(": ").append(((long[])var15.get(var35).getValue())[0]).append(", ").append(((long[])var15.get(var35).getValue())[1]).append("\n");
      }

      ArrayList<Map.Entry<Ref<EntityStore>, double[]>> var36 = new ArrayList<>(BY_NPC.entrySet());
      var36.sort((var0x, var1x) -> Double.compare(((double[])var1x.getValue())[0], ((double[])var0x.getValue())[0]));
      var0.append("  NPCs changing most (changes, where last):\n");

      for(int var37 = 0; var37 < Math.min(10, var36.size()); ++var37) {
         double[] var18 = (double[])var36.get(var37).getValue();
         var0.append("    ").append((String)NPC_TYPE.getOrDefault(var36.get(var37).getKey(), "?")).append(": ").append((long)var18[0]).append(" at ").append(Math.round(var18[1])).append(", ").append(Math.round(var18[2])).append(", ").append(Math.round(var18[3])).append("\n");
      }

      var var38 = threadAlloc();
      HashMap<String, Long> var39 = new HashMap<>();
      long var19 = 0L;

      for(var var22 : var38.entrySet()) {
         Long var23 = allocStart == null ? null : (Long)allocStart.get(var22.getKey());
         long var24 = (Long)var22.getValue() - (var23 == null ? 0L : var23);
         if (var24 > 0L) {
            String var26 = ((String)threadNames.getOrDefault(var22.getKey(), "?")).replaceAll("[0-9]+", "#");
            var39.merge(var26, var24, Long::sum);
            var19 += var24;
         }
      }

      ArrayList<Map.Entry<String, Long>> var40 = new ArrayList<>(var39.entrySet());
      var40.sort((var0x, var1x) -> Long.compare((Long)var1x.getValue(), (Long)var0x.getValue()));
      var0.append("MEMORY ALLOCATED by threads alive at the end: ").append(var19 >> 20).append(" MB = ").append(Math.round((double)(var19 >> 20) / (var2 * (double)60.0F))).append(" MB/s\n");

      for(int var41 = 0; var41 < Math.min(10, var40.size()); ++var41) {
         var0.append("    ").append((String)var40.get(var41).getKey()).append(": ").append((Long)var40.get(var41).getValue() >> 20).append(" MB\n");
      }

      var var42 = gc();
      StringBuilder var43 = new StringBuilder();

      for(var var25 : var42.entrySet()) {
         long[] var47 = gcStart == null ? null : (long[])gcStart.get(var25.getKey());
         long var27 = ((long[])var25.getValue())[0] - (var47 == null ? 0L : var47[0]);
         long var29 = ((long[])var25.getValue())[1] - (var47 == null ? 0L : var47[1]);
         var43.append(var43.length() > 0 ? "; " : "").append((String)var25.getKey()).append(": ").append(var27).append(" collections, ").append(var29).append(" ms");
      }

      var0.append("GARBAGE COLLECTION: ").append(var43).append("\n");
      String var45 = oldAfterGc();
      Runtime var46 = Runtime.getRuntime();
      var0.append("MEMORY: max ").append(var46.maxMemory() >> 20).append(" MB, in use now ").append(var46.totalMemory() - var46.freeMemory() >> 20).append(" MB, ").append(var45).append("\n");
      var0.append("JAVA: ").append(System.getProperty("java.vm.name")).append(" ").append(System.getProperty("java.version")).append(", ").append(var46.availableProcessors()).append(" processors, settings ").append(ManagementFactory.getRuntimeMXBean().getInputArguments()).append("\n");
      Object var49 = jfr;
      jfr = null;

      String var48;
      try {
         var48 = var49 == null ? null : LagJfr.stop(var49, var0, var5);
      } catch (Throwable var31) {
         var48 = "Flight recorder failed: " + String.valueOf(var31);
      }

      if (var49 == null) {
         var0.append("FLIGHT RECORDER: not available on this server's Java\n");
      }

      var1.append("[Aetherfolk] Lag watch done (").append(String.format("%.1f", var2)).append(" min, world ").append(var5).append(").\n");
      var1.append("Chunk saves: ").append(var6).append(", copying ").append(Math.round((double)var8 / var2)).append(" entities a minute.");
      if (!var10.isEmpty()) {
         long var28 = (Long)var10.get(0).getKey();
         long[] var30 = (long[])var10.get(0).getValue();
         var1.append(" Most: column ").append((int)(var28 >> 32) * 32).append(", ").append((int)var28 * 32).append(" (").append(var30[0]).append(" saves, up to ").append(var30[5]).append(" entities).");
      }

      var1.append("\nNPC section changes: ").append(var33).append(" (up/down ").append(var13).append(")");
      if (!var15.isEmpty()) {
         var1.append(", most ").append((String)var15.get(0).getKey()).append(" ").append(((long[])var15.get(0).getValue())[0]);
      }

      var1.append(".\nMemory: ").append(Math.round((double)(var19 >> 20) / (var2 * (double)60.0F))).append(" MB/s allocated; ").append(var43).append("; ").append(var45).append(".");
      if (var48 != null) {
         var1.append("\n").append(var48);
      }

      var1.append("\nThe full report is in the server log (search LAG WATCH REPORT).");
   }

   private static Map<Long, Long> threadAlloc() {
      HashMap<Long, Long> var0 = new HashMap<>();
      HashMap<Long, String> var1 = new HashMap<>();

      try {
         ThreadMXBean var2 = (ThreadMXBean)ManagementFactory.getThreadMXBean();
         if (!var2.isThreadAllocatedMemoryEnabled()) {
            var2.setThreadAllocatedMemoryEnabled(true);
         }

         for(Thread var4 : Thread.getAllStackTraces().keySet()) {
            long var5 = var2.getThreadAllocatedBytes(var4.threadId());
            if (var5 >= 0L) {
               var0.put(var4.threadId(), var5);
               var1.put(var4.threadId(), var4.getName());
            }
         }
      } catch (Throwable var7) {
      }

      if (threadNames == null) {
         threadNames = new ConcurrentHashMap<>();
      }

      threadNames.putAll(var1);
      return var0;
   }

   private static Map<String, long[]> gc() {
      HashMap<String, long[]> var0 = new HashMap<>();

      for(GarbageCollectorMXBean var2 : ManagementFactory.getGarbageCollectorMXBeans()) {
         var0.put(var2.getName(), new long[]{var2.getCollectionCount(), var2.getCollectionTime()});
      }

      return var0;
   }

   private static String oldAfterGc() {
      for(MemoryPoolMXBean var1 : ManagementFactory.getMemoryPoolMXBeans()) {
         String var2 = var1.getName().toLowerCase();
         if (var1.getType() == MemoryType.HEAP && (var2.contains("old") || var2.contains("tenured"))) {
            MemoryUsage var3 = var1.getCollectionUsage();
            if (var3 != null) {
               long var10000 = var3.getUsed() >> 20;
               return "old memory after the last collection " + var10000 + " MB (" + var1.getName() + ")";
            }
         }
      }

      return "old memory after collection: not reported by this collector";
   }

   static final class SaveWatch extends EntityEventSystem<ChunkStore, ChunkSaveEvent> {
      SaveWatch() {
         super(ChunkSaveEvent.class);
      }

      @Nonnull
      public Query<ChunkStore> getQuery() {
         return WorldChunk.getComponentType();
      }

      public void handle(int var1, @Nonnull ArchetypeChunk<ChunkStore> var2, @Nonnull Store<ChunkStore> var3, @Nonnull CommandBuffer<ChunkStore> var4, @Nonnull ChunkSaveEvent var5) {
         if (LagProbe.watching) {
            try {
               WorldChunk var6 = var5.getChunk();
               if (var6 == null) {
                  return;
               }

               int var7 = 0;
               boolean var8 = var6.getNeedsSaving();
               boolean var9 = false;
               boolean var10 = false;
               List<Ref<ChunkStore>> var11 = var3.getExternalData().getLoadedSectionReferences(var6.getX(), var6.getZ());
               if (var11 != null) {
                  for(var var15 : var11) {
                     if (var15 != null && var15.isValid()) {
                        EntitySection var16 = (EntitySection)var3.getComponent(var15, EntitySection.getComponentType());
                        if (var16 != null) {
                           var7 += var16.getEntityReferences().size() + var16.getEntityHolders().size();
                           var10 |= var16.needsSaving();
                        }

                        ChunkSection var17 = (ChunkSection)var3.getComponent(var15, ChunkSection.getComponentType());
                        if (var17 != null) {
                           var8 |= var17.needsSaving();
                        }

                        BlockComponentSection var18 = (BlockComponentSection)var3.getComponent(var15, BlockComponentSection.getComponentType());
                        if (var18 != null) {
                           var9 |= var18.needsSaving();
                        }
                     }
                  }
               }

               long[] var20 = (long[])LagProbe.SAVES.computeIfAbsent(LagProbe.colKey(var6.getX(), var6.getZ()), (var0) -> new long[6]);
               var20[0]++;
               var20[1] += (long)var7;
               if (var8) {
                  var20[2]++;
               }

               if (var9) {
                  var20[3]++;
               }

               if (var10) {
                  var20[4]++;
               }

               var20[5] = Math.max(var20[5], (long)var7);
            } catch (Throwable var19) {
            }

         }
      }
   }

   static final class Crossings extends EntityTickingSystem<EntityStore> {
      @Nonnull
      public Query<EntityStore> getQuery() {
         return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
      }

      public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
         if (LagProbe.watching) {
            try {
               TransformComponent var6 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
               if (var6 == null || var6.getPosition() == null) {
                  return;
               }

               double var7 = var6.getPosition().x;
               double var9 = var6.getPosition().y;
               double var11 = var6.getPosition().z;
               int var13 = (int)Math.floor(var7) >> 5;
               int var14 = (int)Math.floor(var9) >> 5;
               int var15 = (int)Math.floor(var11) >> 5;
               long var16 = (long)(var13 & 2097151) << 42 | (long)(var14 & 2097151) << 21 | (long)(var15 & 2097151);
               var var18 = var3.getReferenceTo(var2);
               Long var19 = (Long)LagProbe.LAST_SECTION.put(var18, var16);
               if (var19 == null || var19 == var16) {
                  return;
               }

               int var20 = (int)(var19 >> 21 & 2097151L);
               if ((var20 & 1048576) != 0) {
                  var20 |= -2097152;
               }

               boolean var21 = var20 != var14;
               NPCComponent var22 = (NPCComponent)var3.getComponent(var2, NPCComponent.getComponentType());
               String var23 = var22 != null && var22.getRoleName() != null ? var22.getRoleName() : "npc";
               long[] var24 = (long[])LagProbe.CROSS.computeIfAbsent(var23, (var0) -> new long[2]);
               var24[0]++;
               if (var21) {
                  var24[1]++;
               }

               ((long[])LagProbe.CROSS_AT.computeIfAbsent(LagProbe.colKey(var13, var15), (var0) -> new long[1]))[0]++;
               LagProbe.NPC_TYPE.put(var18, var23);
               double[] var25 = (double[])LagProbe.BY_NPC.computeIfAbsent(var18, (var0) -> new double[4]);
               var25[0]++;
               var25[1] = var7;
               var25[2] = var9;
               var25[3] = var11;
            } catch (Throwable var26) {
            }

         }
      }
   }
}
