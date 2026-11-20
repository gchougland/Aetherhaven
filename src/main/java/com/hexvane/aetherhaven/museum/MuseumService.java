package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.shopspot.ShopSpotItemDelivery;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.VillagerBefriendableResolver;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Donations and their rewards. Everything here runs on the world thread. The rules are in {@link MuseumPolicy}; this
 * class moves the items, saves the town and tells the other features.
 */
public final class MuseumService {
    /** The building a town needs before its Museum opens. Built by another feature; may not exist on a server. */
    public static final String CONSTRUCTION = "plot_museum";
    /** The Curator's role. The Museum works without that villager; only the reputation reward needs them. */
    public static final String CURATOR_ROLE = "Aetherhaven_Curator";
    public static final String LANG = "aetherhaven_museum.";
    /**
     * Off: nothing is donated from a page (the Museum contract). Exhibits go on show only through the walk-in
     * galleries ({@link MuseumDonations}), so the town record and the displays never disagree.
     */
    static final boolean PAGE_DONATIONS = false;
    public static final String KEY_WING_LOG = LANG + "log.wingCompleted";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();

    private MuseumService() {}

    /** What one donation did. {@code refusal} is {@link MuseumPolicy.Refusal#NONE} when the exhibit went on show. */
    public record Outcome(
        @Nonnull MuseumPolicy.Refusal refusal, int rewardsPaid, boolean rewardWaiting, boolean wingCompleted
    ) {
        public boolean donated() {
            return refusal == MuseumPolicy.Refusal.NONE;
        }
    }

    /** Reward steps handed over just now, and whether one is still waiting for room in the pack. */
    public record Payout(int paid, boolean waiting) {}

    public static boolean available() {
        return AetherhavenFeatures.isLoaded(AetherhavenPluginIds.MUSEUM);
    }

    public static boolean hasMuseum(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town) {
        return town.findCompletePlotWithConstruction(plugin.getConstructionCatalog(), CONSTRUCTION) != null;
    }

    /**
     * Opens the Museum page of the player's active town. With {@code requireBuilding} the town needs a completed
     * Museum; without it (operators and tests) any town the player belongs to will do.
     */
    public static boolean open(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PlayerRef playerRef, boolean requireBuilding
    ) {
        return open(ref, store, playerRef, requireBuilding, null);
    }

    /**
     * The same, for one named town when {@code townId} is given: the town of the Curator the player is talking to.
     * Returns whether the page opened; when it did not, the player got a chat line saying why.
     */
    public static boolean open(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store,
        @Nonnull PlayerRef playerRef,
        boolean requireBuilding,
        @Nullable UUID townId
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Player player = store.getComponent(ref, Player.getComponentType());
        if (plugin == null || player == null) {
            return false;
        }
        if (!available()) {
            playerRef.sendMessage(Message.translation(LANG + "chat.unavailable"));
            return false;
        }
        World world = store.getExternalData().getWorld();
        UUID inside = MuseumInteriorService.townIdOf(world);
        if (inside != null) {
            // Inside a town's galleries the ledger is that town's own, and guests may read it, as at the Ledger block.
            if (AetherhavenWorldRegistries.getTownAcrossWorlds(inside, null) == null) {
                playerRef.sendMessage(Message.translation(LANG + "chat.noTown"));
                return false;
            }
            player.getPageManager().openCustomPage(ref, store, new MuseumPage(playerRef, inside, false, true));
            return true;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord named = townId == null ? null : tm.getTown(townId);
        TownRecord town = named != null && named.hasMemberOrOwner(playerRef.getUuid())
            ? named : TownPlayerResolution.resolveActiveTown(world, store, ref, tm);
        if (town == null || !town.hasMemberOrOwner(playerRef.getUuid())) {
            playerRef.sendMessage(Message.translation(LANG + "chat.noTown"));
            return false;
        }
        if (requireBuilding && !hasMuseum(plugin, town)) {
            playerRef.sendMessage(Message.translation(LANG + "chat.needBuilding"));
            return false;
        }
        player.getPageManager().openCustomPage(ref, store, new MuseumPage(playerRef, town.getTownId(), requireBuilding));
        return true;
    }

    /**
     * Takes one of the item from the player and puts it on show. Nothing changes when the rules refuse it. Saves the
     * town, pays every reward step now reached, then posts the events.
     */
    @Nonnull
    public static Outcome donate(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull MuseumWing wing,
        @Nonnull String itemId
    ) {
        if (!PAGE_DONATIONS) {
            // Exhibits are donated only in the walk-in galleries, at their display or the donation crate.
            playerRef.sendMessage(Message.translation(LANG + "chat.donateInGalleries"));
            return new Outcome(MuseumPolicy.Refusal.NOT_HELD, 0, false, false);
        }
        ItemContainer inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        int held = inventory == null ? 0 : InventoryMaterials.count(inventory, itemId);
        TownMuseum museum = town.getMuseum();
        MuseumPolicy.Refusal refusal = MuseumPolicy.check(museum, wing, itemId, held);
        if (refusal != MuseumPolicy.Refusal.NONE) {
            return new Outcome(refusal, 0, false, false);
        }
        if (inventory == null || !takeOne(inventory, itemId)) {
            return new Outcome(MuseumPolicy.Refusal.NOT_HELD, 0, false, false);
        }
        long day = VillagerReputationService.currentGameEpochDay(store);
        String donor = playerRef.getUsername() == null ? "" : playerRef.getUsername();
        MuseumPolicy.record(museum, wing, itemId, donor, playerRef.getUuid().toString(), day);

        TownMuseum.WingState state = museum.wing(wing.id());
        boolean completedNow = MuseumPolicy.complete(museum, wing) && !state.completed();
        if (completedNow) {
            state.markCompleted();
            Map<String, String> params = new LinkedHashMap<>();
            params.put("donor", donor);
            // The town log translates only this parameter, so the wing's name travels as {location}.
            params.put("_locationKey", wing.nameLangKey());
            TownLogService.appendEntry(town, new TownLogEntry(day, KEY_WING_LOG, params));
        }
        Payout payout = payDue(world, store, ref, playerRef, tm, town, wing, false);
        tm.updateTown(town);

        int donated = MuseumPolicy.donatedCount(museum, wing);
        CuriosityEvents.post(
            CuriosityEvents.MUSEUM_DONATED,
            town.getTownId(),
            playerRef.getUuid(),
            Map.of(
                "wingId", wing.id(),
                "itemId", itemId,
                "donated", Integer.toString(donated),
                "total", Integer.toString(wing.exhibits().size())
            )
        );
        if (completedNow) {
            CuriosityEvents.post(
                CuriosityEvents.MUSEUM_WING_COMPLETED, town.getTownId(), playerRef.getUuid(), Map.of("wingId", wing.id())
            );
            playerRef.sendMessage(
                Message.translation(LANG + "chat.wingCompleted").param("wing", Message.translation(wing.nameLangKey()))
            );
        }
        return new Outcome(MuseumPolicy.Refusal.NONE, payout.paid(), payout.waiting(), completedNow);
    }

    /** Donates everything the player carries that the Museum still lacks, in every wing. Returns the item ids given. */
    @Nonnull
    public static List<String> donateAll(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town
    ) {
        List<String> given = new ArrayList<>();
        if (!PAGE_DONATIONS) {
            playerRef.sendMessage(Message.translation(LANG + "chat.donateInGalleries"));
            return given;
        }
        ItemContainer inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        if (inventory == null) {
            return given;
        }
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            List<MuseumWing.Exhibit> wanted =
                MuseumPolicy.donatable(town.peekMuseum(), wing, id -> InventoryMaterials.count(inventory, id));
            for (MuseumWing.Exhibit exhibit : wanted) {
                if (donate(world, store, ref, playerRef, tm, town, wing, exhibit.itemId()).donated()) {
                    given.add(exhibit.itemId());
                }
            }
        }
        return given;
    }

    /**
     * Hands over every reward step of the wing that is reached and not paid yet. A step whose items do not fit in the
     * pack stays unpaid and waits; it is never paid twice. With {@code save} the town is saved here.
     */
    @Nonnull
    public static Payout payDue(
        @Nonnull World world,
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        @Nonnull MuseumWing wing,
        boolean save
    ) {
        TownMuseum museum = town.getMuseum();
        List<MuseumWing.Reward> due = MuseumPolicy.dueRewards(museum, wing);
        if (due.isEmpty()) {
            return new Payout(0, false);
        }
        ItemContainer inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        int paid = 0;
        boolean waiting = false;
        for (MuseumWing.Reward reward : due) {
            List<ItemStack> stacks = stacksFor(reward);
            boolean room = inventory != null;
            for (ItemStack stack : stacks) {
                room = room && inventory.canAddItemStack(stack);
            }
            if (!room) {
                waiting = true;
                continue;
            }
            // Marked first: whatever happens while giving, a step is never paid twice.
            museum.wing(wing.id()).markPaid(reward.atCount());
            // Each stack was checked alone, so together they may not fit: whatever is left over lands at the player's feet.
            List<ItemStack> overflow = new ArrayList<>();
            for (ItemStack stack : stacks) {
                var added = inventory.addItemStack(stack);
                if (!added.succeeded()) {
                    overflow.add(stack);
                } else if (!ItemStack.isEmpty(added.getRemainder())) {
                    overflow.add(added.getRemainder());
                }
            }
            if (!overflow.isEmpty()) {
                TransformComponent at = store.getComponent(ref, TransformComponent.getComponentType());
                if (at == null || !ShopSpotItemDelivery.dropOnGround(store, overflow, new Vector3d(at.getPosition()))) {
                    LOG.atWarning().log("Museum reward did not fit for %s and could not be dropped", playerRef.getUsername());
                }
            }
            curatorReputation(world, tm, town, playerRef.getUuid(), reward.curatorReputation());
            paid++;
        }
        if (save && paid > 0) {
            tm.updateTown(town);
        }
        return new Payout(paid, waiting);
    }

    /** The stacks a reward step gives: gold coins first, then its items. An item this server does not have is left out. */
    @Nonnull
    static List<ItemStack> stacksFor(@Nonnull MuseumWing.Reward reward) {
        List<ItemStack> stacks = new ArrayList<>();
        if (reward.goldCoins() > 0) {
            stacks.add(new ItemStack(GoldCoinPayment.coinItemId(), reward.goldCoins()));
        }
        for (MuseumWing.RewardItem item : reward.items()) {
            if (Item.getAssetMap().getAsset(item.itemId()) != null) {
                stacks.add(new ItemStack(item.itemId(), item.count()));
            } else {
                LOG.atInfo().log("Museum reward item left out, it does not exist here: %s", item.itemId());
            }
        }
        return stacks;
    }

    private static boolean takeOne(@Nonnull ItemContainer inventory, @Nonnull String itemId) {
        for (short slot = 0; slot < inventory.getCapacity(); slot++) {
            ItemStack stack = inventory.getItemStack(slot);
            if (ItemStack.isEmpty(stack) || !itemId.equals(stack.getItemId())) {
                continue;
            }
            if (inventory.removeItemStackFromSlot(slot, 1).succeeded()) {
                return true;
            }
        }
        return false;
    }

    /** Friendship with the Curator, when the town has one. A town without a Curator simply skips this. */
    static void curatorReputation(
        @Nonnull World world, @Nonnull TownManager tm, @Nonnull TownRecord town, @Nonnull UUID playerUuid, int amount
    ) {
        if (amount <= 0) {
            return;
        }
        UUID curator = curatorUuid(town);
        if (curator == null) {
            return;
        }
        // The reputation call gives nothing when the Curator is not loaded; skip it then, so no empty row goes into the save.
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        Store<EntityStore> entities = world.getEntityStore().getStore();
        if (plugin == null || entities == null
            || !VillagerBefriendableResolver.isBefriendable(entities, entities.getExternalData().getRefFromUUID(curator), plugin)) {
            LOG.atInfo().log("Museum reward: the Curator is not loaded, friendship skipped in town %s", town.getTownId());
            return;
        }
        try {
            VillagerReputationService.addReputationInternal(
                town, world, playerUuid, curator, VillagerReputationService.getOrCreateEntry(town, playerUuid, curator), amount, tm
            );
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Could not add Curator reputation in town %s", town.getTownId());
        }
    }

    @Nullable
    static UUID curatorUuid(@Nonnull TownRecord town) {
        for (ResidentNpcRecord resident : town.getResidentNpcRecords()) {
            if (resident != null && CURATOR_ROLE.equals(resident.getNpcRoleId()) && resident.getLastEntityUuid() != null) {
                return resident.getLastEntityUuid();
            }
        }
        return null;
    }
}
