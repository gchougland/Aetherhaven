package com.hexvane.aetherhaven.stables;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.PrefabLocalOffset;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.production.BarnPenCompatibility;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Sells a horse at the Stablemaster. The horse is the game's own {@code Tamed_Horse}: tamed and mountable, with no
 * owner in the game's rules, so it is a town horse anyone may ride. It appears in the paddock of the town's Stables,
 * only while that spot is loaded, and each player may buy {@link StablesPolicy#MAX_HORSES_PER_PLAYER} per town.
 */
public final class StablesService {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private StablesService() {}

    public static boolean available() {
        return AetherhavenFeatures.isLoaded(AetherhavenPluginIds.STABLES);
    }

    /**
     * Runs the sale for the player talking to {@code npcRef}. Call on the world thread and outside a tick system
     * (the dialogue's after-close hook, or {@code world.execute}).
     */
    public static void buyHorse(
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef
    ) {
        if (!available() || !playerRef.isValid()) {
            return;
        }
        PlayerRef recipient = store.getComponent(playerRef, PlayerRef.getComponentType());
        UUIDComponent playerId = store.getComponent(playerRef, UUIDComponent.getComponentType());
        TownVillagerBinding binding =
            npcRef == null || !npcRef.isValid() ? null : store.getComponent(npcRef, TownVillagerBinding.getComponentType());
        if (recipient == null || playerId == null || binding == null || binding.getTownId() == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager towns = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = towns.getTown(binding.getTownId());
        if (town == null) {
            return;
        }
        UUID player = playerId.getUuid();
        // Only the town's own people buy here: the permission lookup answers yes for a stranger, treasury included.
        if (!town.hasMemberOrOwner(player)) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.failed"));
            return;
        }
        PlotInstance plot = town.findCompletePlotWithConstruction(plugin.getConstructionCatalog(), StablesPolicy.CONSTRUCTION_ID);
        Vector3i paddock = plot == null ? null : paddockWorldPoint(plot);
        CombinedItemContainer inventory = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        boolean allowTreasury = town.playerCanSpendTreasuryGold(player);
        int already = town.peekStables() == null ? 0 : town.peekStables().horsesBought(player);
        boolean loaded = paddock != null && paddockLoaded(world, paddock);
        boolean canAfford = inventory != null && GoldCoinPayment.canAfford(town, inventory, StablesPolicy.PRICE_GOLD, allowTreasury);
        StablesPolicy.Refusal refusal = StablesPolicy.check(paddock != null, already, loaded, canAfford);
        if (refusal != StablesPolicy.Refusal.NONE) {
            recipient.sendMessage(Message.translation(StablesPolicy.messageKey(refusal)));
            return;
        }
        if (NPCPlugin.get().getIndex(StablesPolicy.HORSE_ROLE) < 0) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.failed"));
            LOGGER.atWarning().log("Stables: role %s is not loaded, no horse sold", StablesPolicy.HORSE_ROLE);
            return;
        }
        // The paddock spot when it has the clear space the barn asks of a pen; otherwise right beside the Stablemaster.
        boolean inPaddock = BarnPenCompatibility.space(world, plot, paddock) == BarnPenCompatibility.Space.CLEAR;
        TransformComponent keeper = inPaddock ? null : store.getComponent(npcRef, TransformComponent.getComponentType());
        if (!inPaddock && keeper == null) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.failed"));
            return;
        }
        Vector3d at = inPaddock
            ? new Vector3d(paddock.x + 0.5, paddock.y, paddock.z + 0.5)
            : new Vector3d(keeper.getPosition());
        GoldCoinPayment.SpendBreakdown paid =
            GoldCoinPayment.trySpendReturningBreakdown(town, inventory, StablesPolicy.PRICE_GOLD, allowTreasury);
        if (paid == null) {
            recipient.sendMessage(Message.translation(StablesPolicy.messageKey(StablesPolicy.Refusal.NOT_ENOUGH_GOLD)));
            return;
        }
        var spawned = NPCPlugin.get().spawnNPC(store, StablesPolicy.HORSE_ROLE, null, at, Rotation3f.ZERO);
        if (spawned == null || spawned.first() == null || !spawned.first().isValid()) {
            Player payer = store.getComponent(playerRef, Player.getComponentType());
            if (payer != null) {
                GoldCoinPayment.refund(town, payer, playerRef, store, paid);
            }
            towns.updateTown(town);
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.failed"));
            LOGGER.atWarning().log("Stables: the horse did not spawn at %s, gold refunded", at);
            return;
        }
        int count = town.getStables().recordHorse(player);
        towns.updateTown(town);
        recipient.sendMessage(Message.translation(
            inPaddock ? StablesPolicy.messageKey(StablesPolicy.Refusal.NONE) : "aetherhaven_stables.buy.doneBeside"));
        LOGGER.atInfo().log("Stables: %s bought horse %s of %s in town %s", player, count, StablesPolicy.MAX_HORSES_PER_PLAYER, town.getTownId());
        CuriosityEvents.post(CuriosityEvents.HORSE_BOUGHT, town.getTownId(), player, Map.of("horse", StablesPolicy.OFFER_ID));
    }

    /** The paddock spot of a built Stables in world coordinates, or null when the plot has no stored placement. */
    @Nullable
    static Vector3i paddockWorldPoint(@Nonnull PlotInstance plot) {
        if (!plot.hasStoredPrefabWorldAnchor()) {
            return null;
        }
        return plot.getStoredPrefabWorldAnchor().add(PrefabLocalOffset.rotate(
            plot.resolvePrefabYaw(), StablesPolicy.PADDOCK_LOCAL_X, StablesPolicy.PADDOCK_LOCAL_Y, StablesPolicy.PADDOCK_LOCAL_Z));
    }

    /** True when the paddock's chunk is ticking and its section is active. Never loads a chunk. */
    static boolean paddockLoaded(@Nonnull World world, @Nonnull Vector3i point) {
        if (ChunkSectionBlockUtil.worldChunkIfTicking(world, point.x, point.z) == null) {
            return false;
        }
        var chunks = world.getChunkStore();
        var section = chunks.getChunkSectionReferenceAtBlock(point.x, point.y, point.z);
        return section != null && section.isValid()
            && !chunks.getStore().getArchetype(section).contains(ChunkStore.REGISTRY.getNonTickingComponentType());
    }
}
