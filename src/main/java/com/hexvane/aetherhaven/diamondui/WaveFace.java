package com.hexvane.aetherhaven.diamondui;

import com.hexvane.aetherhaven.npc.NpcFaceVisuals;
import com.hexvane.aetherhaven.npc.NpcReputationWaveState;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

final class WaveFace extends EntityTickingSystem<EntityStore> {
   private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
   static final String SMILE = "AetherWalk_Face_Smile";
   static final String TALK_SMILE = "AetherWalk_Face_Talking_Smile";
   static final Set<Integer> HUMANS = ConcurrentHashMap.newKeySet();
   private final Map<Ref<EntityStore>, Long> smiledFor = new ConcurrentHashMap<>();
   private final Map<Ref<EntityStore>, Boolean> human = new ConcurrentHashMap<>();
   private boolean warned;
   private int logged;
   private int sweep;

   @Nonnull
   public Query<EntityStore> getQuery() {
      return Query.<EntityStore>and(NPCComponent.getComponentType(), Query.or(TownVillagerBinding.getComponentType(), TownsfolkCharacterBinding.getComponentType()));
   }

   public void tick(float var1, int var2, @Nonnull ArchetypeChunk<EntityStore> var3, @Nonnull Store<EntityStore> var4, @Nonnull CommandBuffer<EntityStore> var5) {
      var var6 = var3.getReferenceTo(var2);

      try {
         if ((++this.sweep & 4095) == 0) {
            this.smiledFor.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            this.human.keySet().removeIf((var0) -> var0 == null || !var0.isValid());
            if (HUMANS.size() > 20000) {
               HUMANS.clear();
            }
         }

         if (this.human.get(var6) == null) {
            ModelComponent var7 = (ModelComponent)var3.getComponent(var2, ModelComponent.getComponentType());
            String var8 = var7 != null && var7.getModel() != null ? var7.getModel().getModelAssetId() : null;
            String var9 = var7 != null && var7.getModel() != null ? var7.getModel().getModel() : null;
            boolean var10 = var8 != null && var8.contains("Aetherhaven_Human") || var9 != null && var9.endsWith("Characters/Player.blockymodel");
            this.human.put(var6, var10);
            NetworkId var11 = (NetworkId)var3.getComponent(var2, NetworkId.getComponentType());
            if (var10 && var11 != null) {
               HUMANS.add(var11.getId());
            }
         }

         Config var18 = AetherhavenWalkPlugin.config();
         if (!var18.waveSmile || !(Boolean)this.human.get(var6)) {
            return;
         }

         NpcReputationWaveState var19 = (NpcReputationWaveState)var3.getComponent(var2, NpcReputationWaveState.getComponentType());
         long var20 = System.currentTimeMillis();
         if (var19 == null || !var19.isWaveActive(var20)) {
            return;
         }

         long var21 = var19.getWaveUntilMs();
         Long var13 = (Long)this.smiledFor.get(var6);
         if (var13 != null && var13 == var21) {
            return;
         }

         this.smiledFor.put(var6, var21);
         float var14 = Math.max(1.0F, (float)(var21 - var20) / 1000.0F + 0.4F);
         String var15 = Bubbles.speaking(var6) ? "AetherWalk_Face_Talking_Smile" : "AetherWalk_Face_Smile";
         World var16 = ((EntityStore)var4.getExternalData()).getWorld();
         if (var16 == null) {
            return;
         }

         var16.execute(() -> {
            try {
               if (var6.isValid()) {
                  NpcFaceVisuals.playExpression(var6, var15, var14, var6.getStore());
               }
            } catch (Throwable var4x) {
            }

         });
         if (var18.lookDebug && this.logged++ < 10) {
            ((HytaleLogger.Api)LOG.atInfo()).log("[Aetherfolk] a waving villager smiles (" + var15 + ", " + var14 + " s)");
         }
      } catch (Throwable var17) {
         if (!this.warned) {
            this.warned = true;
            ((HytaleLogger.Api)LOG.atWarning()).log("[Aetherfolk] wave smile problem (first shown): " + String.valueOf(var17));
         }
      }

   }
}
