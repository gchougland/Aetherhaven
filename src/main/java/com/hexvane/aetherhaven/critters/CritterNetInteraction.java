package com.hexvane.aetherhaven.critters;

import com.hexvane.aetherhaven.api.CritterCatchService;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hexvane.aetherhaven.production.BarnAnimalBinding;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.AetherhavenNpcSpawnOrigin;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Swinging the Critter Net at a small creature: catch it (or watch it slip away). */
public final class CritterNetInteraction extends SimpleInstantInteraction {
    public static final String NET_ITEM_ID = "Aetherhaven_Critter_Net";
    static final float REACH = 4.0F;

    @Nonnull
    public static final BuilderCodec<CritterNetInteraction> CODEC = BuilderCodec
        .builder(CritterNetInteraction.class, CritterNetInteraction::new, SimpleInstantInteraction.CODEC)
        .documentation("Critter Net swing: catches a listed small creature within reach and gives its critter item.")
        .build();

    @Nonnull
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    public boolean needsRemoteSync() {
        return true;
    }

    @Override
    protected void simulateFirstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldown) {}

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldown) {
        if (SubpluginInteractionGuard.failIfDisabled(context, AetherhavenPluginIds.CRITTERS)) {
            return;
        }
        CommandBuffer<EntityStore> buffer = context.getCommandBuffer();
        Ref<EntityStore> player = context.getEntity();
        if (buffer == null || player == null || !player.isValid() || type != InteractionType.Primary) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        Store<EntityStore> store = buffer.getStore();
        Ref<EntityStore> target = resolveTarget(player, store, context);
        if (target == null || !target.isValid() || target.equals(player)) {
            context.getState().state = InteractionState.Finished;
            return;
        }
        TransformComponent playerPos = store.getComponent(player, TransformComponent.getComponentType());
        TransformComponent targetPos = store.getComponent(target, TransformComponent.getComponentType());
        PlayerRef playerRef = store.getComponent(player, PlayerRef.getComponentType());
        if (playerPos == null || targetPos == null || playerRef == null
            || playerPos.getPosition().distanceSquared(targetPos.getPosition()) > (REACH + 1.0) * (REACH + 1.0)) {
            context.getState().state = InteractionState.Finished;
            return;
        }
        // The swing itself is shared with other mods' nets (hook A1); the Critter Net adds no bonus.
        CritterCatchService.tryCatch(player, target, buffer, 0.0);
        context.getState().state = InteractionState.Finished;
    }

    @Nullable
    static Ref<EntityStore> resolveTarget(
        @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store, @Nonnull InteractionContext context
    ) {
        Ref<EntityStore> targeted = context.getTargetEntity();
        if (targeted != null && targeted.isValid()) {
            return targeted;
        }
        InteractionSyncData sync = context.getClientState();
        if (sync != null && sync.entityId > 0) {
            Ref<EntityStore> fromSync = store.getExternalData().getRefFromNetworkId(sync.entityId);
            if (fromSync != null && fromSync.isValid()) {
                return fromSync;
            }
        }
        return TargetUtil.getTargetEntity(player, REACH, store);
    }

    /** What the catch rules need to know about a creature. Anything unknown counts against catching it. */
    @Nonnull
    public static CritterCatchPolicy.Target describe(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> target) {
        NPCComponent npc = store.getComponent(target, NPCComponent.getComponentType());
        String role = npc == null ? null : npc.getRoleName();
        boolean isPlayer = store.getComponent(target, PlayerRef.getComponentType()) != null;
        boolean villager = has(store, target, TownVillagerBinding::getComponentType);
        boolean townsfolk = has(store, target, TownsfolkCharacterBinding::getComponentType);
        boolean barn = has(store, target, BarnAnimalBinding::getComponentType);
        boolean invulnerable = has(store, target, Invulnerable::getComponentType);
        boolean modSpawned = has(store, target, AetherhavenNpcSpawnOrigin::getComponentType);
        boolean dead = has(store, target, DeathComponent::getComponentType);
        return new CritterCatchPolicy.Target(role, villager, townsfolk, barn, invulnerable, isPlayer, modSpawned, dead);
    }

    /** Whether the creature carries a component. A component type that is not registered cannot be present. */
    private static <T extends Component<EntityStore>> boolean has(
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull java.util.function.Supplier<ComponentType<EntityStore, T>> type
    ) {
        ComponentType<EntityStore, T> t;
        try {
            t = type.get();
        } catch (IllegalStateException notRegistered) {
            return false;
        }
        return t != null && store.getComponent(ref, t) != null;
    }
}
