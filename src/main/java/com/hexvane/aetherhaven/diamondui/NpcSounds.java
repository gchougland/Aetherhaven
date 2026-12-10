package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.BlockSoundEvent;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocksound.config.BlockSoundSet;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

final class NpcSounds extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   private static final Random RND = new Random();
   private final Map<Ref<EntityStore>, Steps> steps = new ConcurrentHashMap<>();
   private final Map<Ref<EntityStore>, Boolean> wanted = new ConcurrentHashMap<>();
   private boolean warned;
   private int sweep;

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      Config var6 = AetherhavenWalkPlugin.config();
      if (var6.npcFootsteps && Switches.npcs()) {
         var var7 = var3.getReferenceTo(var2);

         try {
            if ((++this.sweep & 4095) == 0) {
               this.steps.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
               this.wanted.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            }

            if (!this.wanted(var7, var3, var2, var4)) {
               return;
            }

            TransformComponent var8 = (TransformComponent)var3.getComponent(var2, TransformComponent.getComponentType());
            if (var8 == null) {
               return;
            }

            Vector3d var9 = var8.getPosition();
            Steps var10 = (Steps)this.steps.computeIfAbsent(var7, (var0) -> new Steps());
            if (!var10.init) {
               var10.init = true;
               var10.x = var9.x;
               var10.y = var9.y;
               var10.z = var9.z;
               return;
            }

            double var11 = var9.x - var10.x;
            double var13 = var9.z - var10.z;
            double var15 = var9.y - var10.y;
            var10.x = var9.x;
            var10.y = var9.y;
            var10.z = var9.z;
            double var17 = Math.sqrt(var11 * var11 + var13 * var13);
            if (var17 > (double)2.0F || Math.abs(var15) > (double)1.5F) {
               var10.walked = (double)0.0F;
               return;
            }

            var10.walked += var17;
            if (var10.walked < var6.npcStride) {
               return;
            }

            var10.walked = (double)0.0F;
            if (var4.getComponent(var7, MountedComponent.getComponentType()) != null) {
               return;
            }

            long var19 = System.currentTimeMillis();
            if (var19 >= var10.hearCheck) {
               var10.hearCheck = var19 + 1000L;
               var10.heard = Thoughts.nearestPlayer(var4, var9, var6.npcSoundRange) >= (double)0.0F;
            }

            if (!var10.heard) {
               return;
            }

            World var21 = ((EntityStore)var4.getExternalData()).getWorld();
            if (var21 == null) {
               return;
            }

            int var22 = (int)Math.floor(var9.x);
            int var23 = (int)Math.floor(var9.z);
            int var24 = (int)Math.floor(var9.y - 0.05);
            if (!block(var21, var22, var24, var23, BlockSoundEvent.Walk, var6.npcStepVolume, var4)) {
               block(var21, var22, var24 - 1, var23, BlockSoundEvent.Walk, var6.npcStepVolume, var4);
            }
         } catch (Throwable var25) {
            if (!this.warned) {
               this.warned = true;
               ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] NPC footsteps problem (first shown): " + String.valueOf(var25));
            }
         }

      }
   }

   private boolean wanted(Ref<EntityStore> var1, ArchetypeChunk<EntityStore> var2, int var3, Store<EntityStore> var4) {
      Boolean var5 = (Boolean)this.wanted.get(var1);
      if (var5 == null) {
         boolean var6 = var2.getComponent(var3, TownVillagerBinding.getComponentType()) != null || var2.getComponent(var3, TownsfolkCharacterBinding.getComponentType()) != null;
         if (!var6 && AetherhavenWalkPlugin.config().npcFootstepsNeighbours) {
            try {
               NeighbourTalk.RoleInfo var7 = NeighbourTalk.infoFor(var1, var4);
               var6 = var7 != null && var7.eligible && !NeighbourTalk.isAetherhavenOwn(var1, var4);
            } catch (Throwable var8) {
            }
         }

         var5 = var6;
         this.wanted.put(var1, var5);
      }

      return var5;
   }

   static boolean block(World var0, int var1, int var2, int var3, BlockSoundEvent var4, float var5, Store<EntityStore> var6) {
      try {
         BlockType var7 = ChunkSectionBlockUtil.blockType(var0, var1, var2, var3);
         if (var7 != null && var7 != BlockType.EMPTY) {
            BlockSoundSet var8 = (BlockSoundSet)BlockSoundSet.getAssetMap().getAsset(var7.getBlockSoundSetIndex());
            if (var8 != null && var8.getSoundEventIndices() != null && var8.getSoundEventIndices().containsKey(var4)) {
               int var9 = var8.getSoundEventIndices().getInt(var4);
               if (var9 <= 0) {
                  return false;
               } else {
                  SoundUtil.playSoundEvent3d(var9, SoundCategory.SFX, (double)var1 + (double)0.5F, (double)var2 + (double)1.0F, (double)var3 + (double)0.5F, var5, 0.92F + RND.nextFloat() * 0.16F, var6);
                  return true;
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      } catch (Throwable var10) {
         return false;
      }
   }

   static void interact(World var0, int var1, int var2, int var3, float var4, Store<EntityStore> var5) {
      try {
         BlockType var6 = ChunkSectionBlockUtil.blockType(var0, var1, var2, var3);
         if (var6 == null || var6 == BlockType.EMPTY) {
            return;
         }

         int var7 = var6.getInteractionSoundEventIndex();
         if (var7 > 0) {
            SoundUtil.playSoundEvent3d(var7, SoundCategory.SFX, (double)var1 + (double)0.5F, (double)var2 + (double)0.5F, (double)var3 + (double)0.5F, var4, 0.95F + RND.nextFloat() * 0.1F, var5);
            return;
         }

         block(var0, var1, var2, var3, BlockSoundEvent.Hit, var4 * 0.7F, var5);
      } catch (Throwable var8) {
      }

   }

   private static final class Steps {
      double x;
      double y;
      double z;
      double walked;
      boolean init;
      long hearCheck;
      boolean heard;
   }
}
