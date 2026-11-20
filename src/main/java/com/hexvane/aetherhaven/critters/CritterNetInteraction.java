package com.hexvane.aetherhaven.critters;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.plugin.SubpluginInteractionGuard;
import com.hexvane.aetherhaven.production.BarnAnimalBinding;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.AetherhavenNpcSpawnOrigin;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.entities.NPCEntity;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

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
        CritterCatchPolicy.Target facts = describe(store, target);
        CritterCatalog catalog = CritterCatalog.get();
        // Creatures inside someone else's town (ranch breeding birds, park critters) are theirs, not the net's.
        TownRecord townHere = townAt(store.getExternalData().getWorld(), targetPos.getPosition());
        if (!CritterCatchPolicy.townAllowsCatch(townHere != null, townHere != null && townHere.hasMemberOrOwner(playerRef.getUuid()))) {
            if (catalog.byRole(facts.roleId()) != null && !CritterCatchPolicy.isProtected(facts)) {
                playerRef.sendMessage(Message.translation("aetherhaven_critters.critters.notYourTownCatch"));
            }
            context.getState().state = InteractionState.Finished;
            return;
        }
        CritterCatchPolicy.Outcome outcome = CritterCatchPolicy.swing(catalog, facts, ThreadLocalRandom.current());
        switch (outcome) {
            case PROTECTED, NOT_A_CRITTER -> {
                context.getState().state = InteractionState.Finished;
                return;
            }
            case ESCAPED -> {
                playerRef.sendMessage(Message.translation("aetherhaven_critters.critters.escaped"));
                context.getState().state = InteractionState.Finished;
                return;
            }
            case CAUGHT -> {
            }
        }
        CritterCatalog.Entry entry = catalog.byRole(facts.roleId());
        if (entry == null) {
            context.getState().state = InteractionState.Finished;
            return;
        }
        Vector3d at = new Vector3d(targetPos.getPosition());
        CritterEffects.puff(at, buffer);
        String itemId = entry.itemId();
        String roleId = entry.roleId();
        UUID playerUuid = playerRef.getUuid();
        // The give runs before the removal in the same queue: a second swing at the same creature finds it gone and
        // gives nothing, so one creature can never become two items.
        buffer.run(liveStore -> {
            if (!player.isValid() || !target.isValid()
                || liveStore.getComponent(target, DeathComponent.getComponentType()) != null) {
                return;
            }
            ItemStackTransaction given = Player.giveItem(new ItemStack(itemId, 1), player, liveStore);
            if (!given.succeeded() || !ItemStack.isEmpty(given.getRemainder())) {
                // No room in the bag: the creature hops back out instead of vanishing.
                World world = liveStore.getExternalData().getWorld();
                world.execute(() -> {
                    Store<EntityStore> live = world.getEntityStore().getStore();
                    if (!live.isShutdown() && NPCPlugin.get().getIndex(roleId) >= 0) {
                        NPCPlugin.get().spawnNPC(live, roleId, null, at, Rotation3f.ZERO);
                    }
                });
                playerRef.sendMessage(Message.translation("aetherhaven_critters.critters.bagFull"));
                return;
            }
            playerRef.sendMessage(Message.translation("aetherhaven_critters.critters.caught")
                .param("critter", Message.translation(new ItemStack(itemId, 1).getItem().getTranslationKey())));
            UUID townId = recordInTown(liveStore.getExternalData().getWorld(), at, playerUuid, itemId);
            CuriosityEvents.post(CuriosityEvents.CRITTER_CAUGHT, townId, playerUuid, Map.of("itemId", itemId, "critter", roleId));
        });
        buffer.tryRemoveEntity(target, RemoveReason.REMOVE);
        context.getState().state = InteractionState.Finished;
    }

    /** The town whose land holds this position, or null in the wild. */
    @Nullable
    private static TownRecord townAt(@Nonnull World world, @Nonnull Vector3d at) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return null;
        }
        return AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin)
            .findTownContainingBlock(world.getName(), (int) Math.floor(at.x), (int) Math.floor(at.z));
    }

    /** Counts the catch for the town it happened in, when the catcher belongs to it. Returns that town's id. */
    @Nullable
    private static UUID recordInTown(@Nonnull World world, @Nonnull Vector3d at, @Nonnull UUID playerUuid, @Nonnull String itemId) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return null;
        }
        TownManager manager = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = manager.findTownContainingBlock(world.getName(), (int) Math.floor(at.x), (int) Math.floor(at.z));
        if (town == null || !town.hasMemberOrOwner(playerUuid)) {
            return null;
        }
        town.getCritters().recordCatch(itemId);
        manager.updateTown(town);
        return town.getTownId();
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
    static CritterCatchPolicy.Target describe(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> target) {
        NPCEntity npc = store.getComponent(target, NPCEntity.getComponentType());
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
