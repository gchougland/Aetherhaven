package com.hexvane.aetherhaven.stables;

import com.hexvane.aetherhaven.stables.track.TrainingSession;
import java.util.concurrent.ThreadLocalRandom;
import java.util.ArrayList;
import java.util.List;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.production.BarnPenCompatibility;
import com.hexvane.aetherhaven.stables.mount.MountType;
import com.hexvane.aetherhaven.stables.mount.MountTypeCatalog;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRecord;
import com.hexvane.aetherhaven.stables.mount.OwnedMountRegistry;
import com.hexvane.aetherhaven.stables.mount.OwnedMountService;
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
 * The Stablemaster's trade in horses. A rider may own several (up to the mount type's limit) and picks one as their
 * riding horse: the whistle calls that one, and the rest wait at the Stables. A new horse appears on the Stables'
 * authored paddock spot ({@link StablesPaddock}), facing the way the author chose, only while that spot is loaded, and
 * becomes the riding horse. Wren also buys horses back and replaces lost whistles.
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
        buyMount(plugin, playerRef, store, npcRef, StablesPolicy.MOUNT_TYPE, null);
    }

    /**
     * The sale of a mount of {@code typeId} wearing {@code design} (designer picks; null for a random look). Returns
     * true when the mount was bought. Same threading rules as {@link #buyHorse}.
     */
    public static boolean buyMount(
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull String typeId,
        @Nullable Map<String, String> design
    ) {
        if (!available() || !playerRef.isValid()) {
            return false;
        }
        PlayerRef recipient = store.getComponent(playerRef, PlayerRef.getComponentType());
        UUIDComponent playerId = store.getComponent(playerRef, UUIDComponent.getComponentType());
        TownVillagerBinding binding =
            npcRef == null || !npcRef.isValid() ? null : store.getComponent(npcRef, TownVillagerBinding.getComponentType());
        if (recipient == null || playerId == null || binding == null || binding.getTownId() == null) {
            return false;
        }
        World world = store.getExternalData().getWorld();
        TownManager towns = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = towns.getTown(binding.getTownId());
        if (town == null) {
            return false;
        }
        UUID player = playerId.getUuid();
        // Only the town's own people buy here: the permission lookup answers yes for a stranger, treasury included.
        if (!town.hasMemberOrOwner(player)) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.failed"));
            return false;
        }
        MountType type = MountTypeCatalog.get(typeId);
        if (type == null) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.failed"));
            LOGGER.atWarning().log("Stables: mount type %s is not loaded, no horse sold", typeId);
            return false;
        }
        // The horse ridden until now goes back to the Stables, so nobody may be on it or in a lesson on it.
        Player buyer = store.getComponent(playerRef, Player.getComponentType());
        if (buyer != null && buyer.getMountEntityId() != 0) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.herd.riding"));
            return false;
        }
        if (TrainingSession.of(player) != null) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.herd.inLesson"));
            return false;
        }
        List<OwnedMountRecord> herd = OwnedMountRegistry.list(player, type.id());
        boolean herdFull = herd.size() >= type.maxOwned();
        PlotInstance plot = town.findCompletePlotWithConstruction(plugin.getConstructionCatalog(), StablesPolicy.CONSTRUCTION_ID);
        // The authored paddock spot of this Stables, or the old constant spot for one saved before spots were authored.
        StablesPaddock.Spot spot = StablesPaddock.spot(plot == null ? null : plugin.getConstructionCatalog().get(plot.getConstructionId()));
        Vector3i paddock = plot == null ? null : StablesPaddock.worldCell(spot, plot);
        CombinedItemContainer inventory = InventoryComponent.getCombined(store, playerRef, InventoryComponent.EVERYTHING);
        boolean allowTreasury = town.playerCanSpendTreasuryGold(player);
        boolean loaded = paddock != null && paddockLoaded(world, paddock);
        boolean canAfford = inventory != null && GoldCoinPayment.canAfford(town, inventory, type.priceGold(), allowTreasury);
        StablesPolicy.Refusal refusal = StablesPolicy.check(paddock != null, herdFull, loaded, canAfford);
        if (refusal != StablesPolicy.Refusal.NONE) {
            recipient.sendMessage(Message.translation(StablesPolicy.messageKey(refusal))
                .param("max", Integer.toString(type.maxOwned())).param("gold", Long.toString(type.priceGold())));
            return false;
        }
        if (NPCPlugin.get().getIndex(type.role()) < 0) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.failed"));
            LOGGER.atWarning().log("Stables: role %s is not loaded, no horse sold", type.role());
            return false;
        }
        // The paddock spot when it has the clear space the barn asks of a pen; otherwise right beside the Stablemaster.
        boolean inPaddock = BarnPenCompatibility.space(world, plot, paddock) == BarnPenCompatibility.Space.CLEAR;
        TransformComponent keeper = inPaddock ? null : store.getComponent(npcRef, TransformComponent.getComponentType());
        if (!inPaddock && keeper == null) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.failed"));
            return false;
        }
        Vector3d at = inPaddock
            ? new Vector3d(paddock.x + 0.5, paddock.y, paddock.z + 0.5)
            : new Vector3d(keeper.getPosition());
        GoldCoinPayment.SpendBreakdown paid =
            GoldCoinPayment.trySpendReturningBreakdown(town, inventory, type.priceGold(), allowTreasury);
        if (paid == null) {
            recipient.sendMessage(Message.translation(StablesPolicy.messageKey(StablesPolicy.Refusal.NOT_ENOUGH_GOLD)));
            return false;
        }
        Rotation3f facing = new Rotation3f(0, inPaddock ? StablesPaddock.worldYawRadians(spot, plot) : 0f, 0);
        List<Integer> names = new ArrayList<>();
        for (OwnedMountRecord other : herd) {
            names.add(other.nameIndex());
        }
        OwnedMountRecord[] previous = new OwnedMountRecord[1];
        OwnedMountRecord record = OwnedMountRegistry.create(player, type.id(), previous);
        record.setDesign(design);
        record.setNameIndex(StablesPolicy.pickName(names, ThreadLocalRandom.current().nextInt(StablesPolicy.NAME_COUNT)));
        Ref<EntityStore> horse = OwnedMountService.spawn(store, type, record, player, at, facing);
        if (horse == null) {
            OwnedMountRegistry.remove(player, type.id(), record.id());
            if (previous[0] != null) {
                OwnedMountRegistry.setActive(player, type.id(), previous[0].id());
            }
            Player payer = store.getComponent(playerRef, Player.getComponentType());
            if (payer != null) {
                GoldCoinPayment.refund(town, payer, playerRef, store, paid);
            }
            towns.updateTown(town);
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.failed"));
            LOGGER.atWarning().log("Stables: the horse did not spawn at %s, gold refunded", at);
            return false;
        }
        // The horse ridden until now goes back to the Stables: the whistle calls the new one.
        if (previous[0] != null) {
            OwnedMountService.sendToStables(previous[0]);
        }
        boolean whistled = OwnedMountService.hasWhistle(playerRef, store, type) || OwnedMountService.giveWhistle(playerRef, store, type);
        int count = town.getStables().recordHorse(player);
        towns.updateTown(town);
        recipient.sendMessage(Message.translation(
            inPaddock ? StablesPolicy.messageKey(StablesPolicy.Refusal.NONE) : "aetherhaven_stables.buy.doneBeside")
            .param("name", Message.translation(nameKey(record))));
        if (!whistled) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.whistleLater"));
        }
        LOGGER.atInfo().log("Stables: %s bought a horse (sale %s in town %s)", player, count, town.getTownId());
        CuriosityEvents.post(CuriosityEvents.HORSE_BOUGHT, town.getTownId(), player, Map.of("horse", StablesPolicy.OFFER_ID));
        return true;
    }

    /** The lang key of a mount's stable name. */
    @Nonnull
    public static String nameKey(@Nonnull OwnedMountRecord record) {
        int index = record.nameIndex();
        return index < 0 ? "aetherhaven_stables.name.none" : "aetherhaven_stables.name." + index;
    }

    /**
     * Makes {@code mountId} the rider's riding horse. The one ridden until now goes back to the Stables; the new one
     * answers the next whistle. Refused while riding or during a lesson. Returns true when it changed.
     */
    public static boolean chooseMount(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String typeId, @Nonnull String mountId
    ) {
        PlayerRef recipient = store.getComponent(playerRef, PlayerRef.getComponentType());
        Player rider = store.getComponent(playerRef, Player.getComponentType());
        if (recipient == null || rider == null) {
            return false;
        }
        UUID player = recipient.getUuid();
        OwnedMountRecord chosen = OwnedMountRegistry.byId(player, typeId, mountId);
        if (chosen == null || chosen.active()) {
            return false;
        }
        if (rider.getMountEntityId() != 0) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.herd.riding"));
            return false;
        }
        if (TrainingSession.of(player) != null) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.herd.inLesson"));
            return false;
        }
        OwnedMountRecord before = OwnedMountRegistry.setActive(player, typeId, mountId);
        if (before != null) {
            OwnedMountService.sendToStables(before);
        }
        recipient.sendMessage(Message.translation("aetherhaven_stables.herd.chosen").param("name", Message.translation(nameKey(chosen))));
        return true;
    }

    /**
     * Sells {@code mountId} back to Wren for {@link StablesPolicy#sellPrice}. Refused while riding it or during a lesson.
     * Gold that does not fit in the pack goes to the town treasury. Returns true when it was sold.
     */
    public static boolean sellMount(
        @Nonnull AetherhavenPlugin plugin,
        @Nonnull Ref<EntityStore> playerRef,
        @Nonnull Store<EntityStore> store,
        @Nullable Ref<EntityStore> npcRef,
        @Nonnull String typeId,
        @Nonnull String mountId
    ) {
        PlayerRef recipient = store.getComponent(playerRef, PlayerRef.getComponentType());
        Player seller = store.getComponent(playerRef, Player.getComponentType());
        MountType type = MountTypeCatalog.get(typeId);
        TownVillagerBinding binding =
            npcRef == null || !npcRef.isValid() ? null : store.getComponent(npcRef, TownVillagerBinding.getComponentType());
        if (recipient == null || seller == null || type == null || binding == null || binding.getTownId() == null) {
            return false;
        }
        UUID player = recipient.getUuid();
        OwnedMountRecord record = OwnedMountRegistry.byId(player, typeId, mountId);
        if (record == null) {
            return false;
        }
        if (OwnedMountService.isRiding(playerRef, store, record)) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.herd.riding"));
            return false;
        }
        if (TrainingSession.of(player) != null) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.herd.inLesson"));
            return false;
        }
        TownManager towns = AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin);
        TownRecord town = towns.getTown(binding.getTownId());
        long price = StablesPolicy.sellPrice(type, record.levels());
        String name = nameKey(record);
        UUID entity = record.entityUuid();
        String worldName = record.world();
        long generation = record.generation();
        OwnedMountRegistry.remove(player, typeId, mountId);
        OwnedMountService.removeLoadedCopy(entity, worldName, generation);
        long treasuryBefore = town == null ? 0L : town.getTreasuryGoldCoinCount();
        GoldCoinPayment.refund(town, seller, playerRef, store, new GoldCoinPayment.SpendBreakdown(0L, price));
        boolean toTreasury = town != null && town.getTreasuryGoldCoinCount() > treasuryBefore;
        if (town != null) {
            towns.updateTown(town);
        }
        recipient.sendMessage(Message.translation(toTreasury ? "aetherhaven_stables.herd.soldTreasury" : "aetherhaven_stables.herd.sold")
            .param("name", Message.translation(name)).param("gold", Long.toString(price)));
        return true;
    }

    /** A rider who owns a horse and has lost the whistle gets a new one, free. */
    public static void replaceWhistle(@Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store) {
        PlayerRef recipient = store.getComponent(playerRef, PlayerRef.getComponentType());
        MountType type = MountTypeCatalog.get(StablesPolicy.MOUNT_TYPE);
        if (recipient == null || type == null || OwnedMountRegistry.get(recipient.getUuid(), type.id()) == null) {
            return;
        }
        if (OwnedMountService.hasWhistle(playerRef, store, type)) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.haveWhistle"));
        } else if (OwnedMountService.giveWhistle(playerRef, store, type)) {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.newWhistle"));
        } else {
            recipient.sendMessage(Message.translation("aetherhaven_stables.buy.inventoryFull"));
        }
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
