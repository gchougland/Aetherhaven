package com.hexvane.aetherhaven.ui;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.api.VillagerBuyers;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.shop.VillagerBuying;
import com.hexvane.aetherhaven.shopspot.ShopListingText;
import com.hexvane.aetherhaven.shopspot.ShopSpotItemDelivery;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogService;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.AetherhavenRoleLabels;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The page on which a player sells to a villager: every stack the player carries that an addon priced for the
 * villager's role ({@link VillagerBuyers}), with its picture, and buttons to sell one item, a stack or everything.
 * Opened by the dialogue action {@code open_buy_page}. The base takes the items, pays the coins and writes the sale
 * into the town log; the addon only names prices.
 */
public final class VillagerBuyPage extends AetherhavenInteractiveCustomUIPage<VillagerBuyPage.Data> implements ShowsTownGold {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String MSG = "aetherhaven_shop.aetherhaven.shop.sell.";
    /** The town log line for a sale to a villager. */
    public static final String KEY_LOG = MSG + "log";
    /** Sent by {@code open_buy_page} when no addon buys for the villager. */
    public static final String KEY_NOT_BUYING = MSG + "notBuying";
    private static final String COLOR_PLAIN = "#e8dcc8";
    private static final String COLOR_REFUSED = "#d98a80";

    @Nonnull
    private final String npcRoleId;
    @Nullable
    private final Ref<EntityStore> npcRef;
    @Nonnull
    private final String villagerName;
    private final boolean diamond;
    private boolean appended;
    /** Goes up with every list sent. A press that carries an older number was aimed at a list that is gone. */
    private long frame;
    private List<VillagerBuying.Offer> shown = List.of();
    @Nullable
    private Message status;
    private boolean statusRefused;

    public VillagerBuyPage(@Nonnull PlayerRef player, @Nonnull String npcRoleId, @Nullable Ref<EntityStore> npcRef) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Data.CODEC);
        var styles = PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(player);
        this.npcRoleId = npcRoleId.trim();
        this.npcRef = npcRef;
        this.villagerName = AetherhavenRoleLabels.displayNameForRoleId(this.npcRoleId);
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref,
        @Nonnull UICommandBuilder c,
        @Nonnull UIEventBuilder e,
        @Nonnull Store<EntityStore> store
    ) {
        if (!appended) {
            c.append(diamond ? "Aetherhaven/VillagerBuyPage_Diamond.ui" : "Aetherhaven/VillagerBuyPage.ui");
            appended = true;
        }
        CombinedItemContainer bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
        shown = VillagerBuying.offers(npcRoleId, bag);
        frame++;
        String frameText = Long.toString(frame);
        String coin = GoldCoinPayment.coinItemId();

        c.set("#BuyerTitle.TextSpans", Message.translation(MSG + "title").param("name", villagerName));
        c.set("#BuyerPortrait.AssetPath", NpcPortraitProvider.portraitPathForRoleId(npcRoleId));
        if (!diamond) c.set("#BuyerName.TextSpans", Message.raw(villagerName));
        c.set("#BuyerNote.TextSpans", Message.translation(MSG + "note"));
        c.set("#PurseIcon.ItemId", coin);
        c.set("#PurseLabel.TextSpans", Message.translation(MSG + "purse"));
        c.set("#PurseValue.TextSpans", Message.raw(Long.toString(InventoryMaterials.count(bag, coin))));

        c.clear("#SellRows");
        for (int i = 0; i < shown.size(); i++) {
            VillagerBuying.Offer offer = shown.get(i);
            c.append("#SellRows", diamond ? "Aetherhaven/VillagerBuyRow_Diamond.ui" : "Aetherhaven/VillagerBuyRow.ui");
            String row = "#SellRows[" + i + "]";
            Message name = ShopListingText.name(offer.stack());
            Message details = ShopListingText.details(offer.stack());
            StackIcons.show(c, row + " #Tile", offer.stack());
            c.set(row + " #Tile.TooltipTextSpans", details == null ? name : Message.join(name, Message.raw("\n"), details));
            c.set(row + " #RowName.TextSpans", name);
            c.set(
                row + " #RowDetail.TextSpans",
                details != null ? details : Message.translation(MSG + "carried").param("count", Integer.toString(offer.count())));
            c.set(row + " #CoinIcon.ItemId", coin);
            c.set(row + " #RowEach.TextSpans", Message.translation(MSG + "each").param("gold", Integer.toString(offer.priceEach())));
            c.set(
                row + " #RowTotal.TextSpans",
                Message.translation(MSG + "stackTotal")
                    .param("count", Integer.toString(offer.count()))
                    .param("gold", Long.toString(offer.total())));
            c.set(row + " #SellOne.TextSpans", Message.translation(MSG + "one"));
            c.set(row + " #SellStack.TextSpans", Message.translation(MSG + "stack").param("count", Integer.toString(offer.count())));
            // Selling one of one is the same press as selling the stack.
            c.set(row + " #SellOne.Disabled", offer.count() <= 1);
            String slot = Short.toString(offer.slot());
            e.addEventBinding(
                CustomUIEventBindingType.Activating,
                row + " #SellOne",
                new EventData().append("Action", "SellOne").append("Slot", slot).append("Frame", frameText),
                false);
            e.addEventBinding(
                CustomUIEventBindingType.Activating,
                row + " #SellStack",
                new EventData().append("Action", "SellStack").append("Slot", slot).append("Frame", frameText),
                false);
        }

        boolean nothing = shown.isEmpty();
        c.set("#EmptyBox.Visible", nothing);
        c.set("#EmptyIcon.ItemId", coin);
        c.set("#EmptyNote.TextSpans", Message.translation(MSG + "empty").param("name", villagerName));
        c.set("#SellStatus.TextSpans", status != null ? status : Message.raw(""));
        c.set("#SellStatus.Style.TextColor", statusRefused ? COLOR_REFUSED : COLOR_PLAIN);
        c.set("#TotalIcon.ItemId", coin);
        c.set("#TotalIcon.Visible", !nothing);
        c.set(
            "#TotalLine.TextSpans",
            nothing
                ? Message.raw("")
                : Message.translation(MSG + "total").param("gold", Long.toString(VillagerBuying.worth(shown))));
        c.set("#SellEverything.TextSpans", Message.translation(MSG + "everything"));
        c.set("#SellEverything.Disabled", nothing);
        c.set("#CloseBuy.TextSpans", Message.translation(MSG + "close"));
        e.addEventBinding(
            CustomUIEventBindingType.Activating,
            "#SellEverything",
            new EventData().append("Action", "SellEverything").append("Frame", frameText),
            false);
        e.addEventBinding(
            CustomUIEventBindingType.Activating, "#CloseBuy", new EventData().append("Action", "Close").append("Frame", frameText), false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (data.action == null) {
            return;
        }
        if ("Close".equals(data.action)) {
            close();
            return;
        }
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            return;
        }
        if (!Long.toString(frame).equals(data.frame)) {
            say(Message.translation(MSG + "changed"), true);
        } else {
            switch (data.action) {
                case "SellOne", "SellStack" -> sellRow(ref, store, player, data);
                case "SellEverything" -> sellEverything(ref, store, player);
                default -> {
                    return;
                }
            }
        }
        UICommandBuilder c = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        build(ref, c, e, store);
        sendUpdate(c, e, false);
    }

    private void sellRow(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Player player, @Nonnull Data data
    ) {
        VillagerBuying.Offer offer = offerInSlot(data.slot);
        if (offer == null) {
            say(Message.translation(MSG + "changed"), true);
            return;
        }
        CombinedItemContainer bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
        int quantity = "SellOne".equals(data.action) ? 1 : offer.count();
        VillagerBuying.Sale sale =
            VillagerBuying.sell(npcRoleId, bag, offer.slot(), offer.stack(), quantity, gold -> pay(player, ref, store, gold),
                back -> handBack(player, ref, store, back));
        switch (sale.result()) {
            case CHANGED -> say(Message.translation(MSG + "changed"), true);
            case NO_ROOM -> say(Message.translation(MSG + "noRoom"), true);
            case SOLD -> {
                Map<String, long[]> sold = new LinkedHashMap<>();
                sold.put(offer.stack().getItemId(), new long[] {sale.items(), sale.gold()});
                record(store, sold);
                ItemStack back = sale.givenBack();
                Message line = Message.translation(MSG + (back == null ? "sold" : "soldBack"))
                    .param("count", Integer.toString(sale.items()))
                    .param("item", ShopListingText.name(offer.stack()))
                    .param("gold", Long.toString(sale.gold()));
                if (back != null) {
                    line = line.param("backCount", Integer.toString(back.getQuantity())).param("back", ShopListingText.name(back));
                }
                say(line, false);
            }
        }
    }

    private void sellEverything(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Player player) {
        CombinedItemContainer bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
        Map<String, long[]> sold = new LinkedHashMap<>();
        long items = 0L;
        long gold = 0L;
        boolean noRoom = false;
        for (VillagerBuying.Offer offer : new ArrayList<>(shown)) {
            VillagerBuying.Sale sale =
                VillagerBuying.sell(npcRoleId, bag, offer.slot(), offer.stack(), offer.count(), g -> pay(player, ref, store, g),
                    back -> handBack(player, ref, store, back));
            if (sale.result() == VillagerBuying.Result.NO_ROOM) {
                noRoom = true;
                break;
            }
            if (sale.result() != VillagerBuying.Result.SOLD) {
                continue;
            }
            long[] line = sold.computeIfAbsent(offer.stack().getItemId(), id -> new long[2]);
            line[0] += sale.items();
            line[1] += sale.gold();
            items += sale.items();
            gold += sale.gold();
        }
        record(store, sold);
        if (items > 0L) {
            say(Message.translation(MSG + "soldMany").param("count", Long.toString(items)).param("gold", Long.toString(gold)), false);
        } else {
            say(Message.translation(MSG + (noRoom ? "noRoom" : "changed")), true);
        }
    }

    /**
     * Hands over the coins the way the shops hand over goods: into the bag, and what does not fit falls at the
     * player's feet. False only when nothing at all could be handed over, and then nothing was given.
     */
    private static boolean pay(@Nonnull Player player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, long gold) {
        if (gold <= 0L) {
            return true;
        }
        TransformComponent at = store.getComponent(ref, TransformComponent.getComponentType());
        if (gold > Integer.MAX_VALUE || at == null) {
            return false;
        }
        Vector3i feet = new Vector3i(
            (int) Math.floor(at.getPosition().x), (int) Math.floor(at.getPosition().y), (int) Math.floor(at.getPosition().z));
        return ShopSpotItemDelivery
            .grantAtShop(player, ref, store, null, new ItemStack(GoldCoinPayment.coinItemId(), (int) gold), feet)
            .succeeded();
    }

    /** Hands over what the villager gives back with a sale, as the coins are handed over: bag first, then the ground. */
    private static void handBack(
        @Nonnull Player player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull ItemStack back
    ) {
        TransformComponent at = store.getComponent(ref, TransformComponent.getComponentType());
        if (at == null) {
            player.giveItem(back, ref, store);
            return;
        }
        Vector3i feet = new Vector3i(
            (int) Math.floor(at.getPosition().x), (int) Math.floor(at.getPosition().y), (int) Math.floor(at.getPosition().z));
        ShopSpotItemDelivery.grantAtShop(player, ref, store, null, back, feet);
    }

    /** Writes each kind of item sold into the log of the villager's town, and into the server log. */
    private void record(@Nonnull Store<EntityStore> store, @Nonnull Map<String, long[]> sold) {
        if (sold.isEmpty()) {
            return;
        }
        String seller = playerRef.getUsername();
        for (Map.Entry<String, long[]> line : sold.entrySet()) {
            LOGGER.atInfo().log(
                "%s sold %s x%s to %s for %s gold", seller, line.getKey(), line.getValue()[0], npcRoleId, line.getValue()[1]);
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || npcRef == null || !npcRef.isValid()) {
            return;
        }
        TownVillagerBinding binding = store.getComponent(npcRef, TownVillagerBinding.getComponentType());
        if (binding == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        TownManager local = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = AetherhavenWorldRegistries.getTownAcrossWorlds(binding.getTownId(), local);
        if (town == null) {
            return;
        }
        long day = VillagerReputationService.currentGameEpochDay(store);
        for (Map.Entry<String, long[]> line : sold.entrySet()) {
            TownLogService.appendEntry(
                town, new TownLogEntry(day, KEY_LOG, logParams(seller, villagerName, line.getKey(), line.getValue()[0], line.getValue()[1])));
        }
        TownManager owning = AetherhavenWorldRegistries.townManagerForTown(town);
        (owning != null ? owning : local).updateTown(town);
    }

    /** The parameters of a town log line for a sale to a villager. {@code _itemId} lets the log show the item's name. */
    @Nonnull
    public static Map<String, String> logParams(
        @Nonnull String player, @Nonnull String villager, @Nonnull String itemId, long count, long gold
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("player", player);
        params.put("villager", villager);
        params.put("count", Long.toString(count));
        params.put("gold", Long.toString(gold));
        params.put("_itemId", itemId);
        params.put("item", itemId);
        return params;
    }

    @Nullable
    private VillagerBuying.Offer offerInSlot(@Nullable String slotText) {
        if (slotText == null) {
            return null;
        }
        short slot;
        try {
            slot = Short.parseShort(slotText.trim());
        } catch (NumberFormatException notASlot) {
            return null;
        }
        for (VillagerBuying.Offer offer : shown) {
            if (offer.slot() == slot) {
                return offer;
            }
        }
        return null;
    }

    private void say(@Nonnull Message message, boolean refused) {
        status = message;
        statusRefused = refused;
    }

    /**
     * Opens the page for a player talking to a villager, or tells the player the villager is not buying when no addon
     * priced anything for its role. Call it on the world thread, outside a tick system.
     *
     * @return true when the page was opened
     */
    public static boolean open(
        @Nonnull Ref<EntityStore> playerRef, @Nonnull Store<EntityStore> store, @Nonnull String npcRoleId, @Nullable Ref<EntityStore> npcRef
    ) {
        if (!playerRef.isValid()) {
            return false;
        }
        Player player = store.getComponent(playerRef, Player.getComponentType());
        PlayerRef pr = store.getComponent(playerRef, PlayerRef.getComponentType());
        if (player == null || pr == null) {
            return false;
        }
        if (!VillagerBuyers.hasBuyer(npcRoleId)) {
            pr.sendMessage(Message.translation(KEY_NOT_BUYING));
            return false;
        }
        player.getPageManager().openCustomPage(playerRef, store, new VillagerBuyPage(pr, npcRoleId, npcRef));
        return true;
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC =
            BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action)
                .add()
                .append(new KeyedCodec<>("Slot", Codec.STRING), (d, v) -> d.slot = v, d -> d.slot)
                .add()
                .append(new KeyedCodec<>("Frame", Codec.STRING), (d, v) -> d.frame = v, d -> d.frame)
                .add()
                .build();

        @Nullable
        String action;
        @Nullable
        String slot;
        @Nullable
        String frame;
    }
}
