package com.hexvane.aetherhaven.api;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.critters.CritterCatalog;
import com.hexvane.aetherhaven.critters.CritterCatchPolicy;
import com.hexvane.aetherhaven.critters.CritterEffects;
import com.hexvane.aetherhaven.critters.CritterNetInteraction;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Hook A1: one swing of a critter net at a creature the caller has already chosen, with every rule the Critter Net
 * follows: the protected creatures (villagers, townsfolk, barn and tamed animals, mod NPCs), the town rule (inside a
 * town only its members may catch), the catch chance, the catch count in the town's record, the
 * {@link CuriosityEvents#CRITTER_CAUGHT} event, the bag-full release and the guard against one creature becoming two
 * items. The Critter Net itself calls this with no bonus, so another mod's net behaves exactly like it.
 *
 * <p><b>A caller may</b> pick the target any way it likes (its own reach, cone or raycast) and add a catch bonus.
 * <b>It must</b> call from an interaction or system that hands it the tick's {@link CommandBuffer}: the give and the
 * removal are queued on it, never written to the store directly. The creature is removed and the item given when the
 * buffer drains, so a {@link Outcome#CAUGHT} answer means "caught unless the bag was full", in which case the creature
 * hops back out and the player is told. Messages are the base's own. Safe to call from any plugin's classloader.
 */
public final class CritterCatchService {
    private CritterCatchService() {}

    public enum Outcome {
        /** Caught: the creature is queued for removal and its critter item for the player. */
        CAUGHT,
        /** A catchable creature that slipped away this swing (the player was told). */
        ESCAPED,
        /** Not a creature any critter list names. */
        NOT_A_CRITTER,
        /** It belongs to a town, a barn or a player, or is dead: never caught. */
        PROTECTED,
        /** It is inside a town the player does not belong to (the player was told, when it is a critter). */
        NOT_YOUR_TOWN,
        /** The player or the creature is missing or has no position. */
        NO_TARGET,
        /** The Critters feature is turned off on this server. */
        DISABLED
    }

    /**
     * One swing. {@code bonusChance} is added to the creature's catch chance (0 for the Critter Net; may be negative).
     */
    @Nonnull
    public static Outcome tryCatch(
        @Nonnull Ref<EntityStore> player,
        @Nonnull Ref<EntityStore> target,
        @Nonnull CommandBuffer<EntityStore> buffer,
        double bonusChance
    ) {
        if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.CRITTERS)) {
            return Outcome.DISABLED;
        }
        if (!player.isValid() || !target.isValid() || target.equals(player)) {
            return Outcome.NO_TARGET;
        }
        Store<EntityStore> store = buffer.getStore();
        TransformComponent targetPos = store.getComponent(target, TransformComponent.getComponentType());
        PlayerRef playerRef = store.getComponent(player, PlayerRef.getComponentType());
        if (targetPos == null || playerRef == null) {
            return Outcome.NO_TARGET;
        }
        CritterCatchPolicy.Target facts = CritterNetInteraction.describe(store, target);
        CritterCatalog catalog = CritterCatalog.get();
        // Creatures inside someone else's town (ranch breeding birds, park critters) are theirs, not the net's.
        TownRecord townHere = townAt(store.getExternalData().getWorld(), targetPos.getPosition());
        if (!CritterCatchPolicy.townAllowsCatch(townHere != null, townHere != null && townHere.hasMemberOrOwner(playerRef.getUuid()))) {
            if (catalog.byRole(facts.roleId()) != null && !CritterCatchPolicy.isProtected(facts)) {
                playerRef.sendMessage(Message.translation("aetherhaven_critters.critters.notYourTownCatch"));
            }
            return Outcome.NOT_YOUR_TOWN;
        }
        CritterCatchPolicy.Outcome outcome = CritterCatchPolicy.swing(catalog, facts, ThreadLocalRandom.current(), bonusChance);
        switch (outcome) {
            case PROTECTED -> {
                return Outcome.PROTECTED;
            }
            case NOT_A_CRITTER -> {
                return Outcome.NOT_A_CRITTER;
            }
            case ESCAPED -> {
                playerRef.sendMessage(Message.translation("aetherhaven_critters.critters.escaped"));
                return Outcome.ESCAPED;
            }
            case CAUGHT -> {
            }
        }
        CritterCatalog.Entry entry = catalog.byRole(facts.roleId());
        if (entry == null) {
            return Outcome.NOT_A_CRITTER;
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
        return Outcome.CAUGHT;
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
}
