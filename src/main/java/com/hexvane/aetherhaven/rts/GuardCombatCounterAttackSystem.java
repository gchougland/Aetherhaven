package com.hexvane.aetherhaven.rts;

import com.hexvane.aetherhaven.npc.NpcSupportUtil;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.builtin.npccombatactionevaluator.memory.TargetMemory;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import javax.annotation.Nonnull;

/** Prompts combat targets to fight back when autonomous town guards engage them. */
public final class GuardCombatCounterAttackSystem extends EntityTickingSystem<EntityStore> {
    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Query.and(TownVillagerBinding.getComponentType(), NPCComponent.getComponentType());
    }

    @Override
    public void tick(
        float dt,
        int index,
        @Nonnull ArchetypeChunk<EntityStore> chunk,
        @Nonnull Store<EntityStore> store,
        @Nonnull CommandBuffer<EntityStore> commandBuffer
    ) {
        TownVillagerBinding binding = chunk.getComponent(index, TownVillagerBinding.getComponentType());
        if (binding == null || !TownVillagerBinding.KIND_GUARD.equals(binding.getKind())) {
            return;
        }
        Ref<EntityStore> guardRef = chunk.getReferenceTo(index);
        NPCComponent npc = chunk.getComponent(index, NPCComponent.getComponentType());
        if (npc == null || npc.getRole() == null) {
            return;
        }
        if (!NpcSupportUtil.stateName(store, guardRef).contains("Combat")) {
            return;
        }
        Ref<EntityStore> targetRef = NpcSupportUtil.markedEntitySupport(guardRef, store)
            .getMarkedEntityRef(RtsGuardCombatSupport.LOCKED_TARGET_SLOT);
        if (targetRef == null || !targetRef.isValid()) {
            return;
        }
        if (!RtsHostileQuery.isGuardThreatTarget(guardRef, targetRef, store)) {
            return;
        }
        if (alreadyRemembersGuard(targetRef, guardRef, store)) {
            return;
        }
        RtsGuardCombatSupport.promptCounterAttack(guardRef, targetRef, store, commandBuffer);
    }

    private static boolean alreadyRemembersGuard(
        @Nonnull Ref<EntityStore> targetRef,
        @Nonnull Ref<EntityStore> guardRef,
        @Nonnull Store<EntityStore> store
    ) {
        TargetMemory memory = store.getComponent(targetRef, TargetMemory.getComponentType());
        if (memory != null && memory.getKnownHostiles().containsKey(guardRef.getIndex())) {
            return true;
        }
        NPCComponent hostile = store.getComponent(targetRef, NPCComponent.getComponentType());
        if (hostile == null || hostile.getRole() == null) {
            return false;
        }
        Ref<EntityStore> locked = NpcSupportUtil.markedEntitySupport(targetRef, store)
            .getMarkedEntityRef(RtsGuardCombatSupport.LOCKED_TARGET_SLOT);
        return guardRef.equals(locked);
    }
}