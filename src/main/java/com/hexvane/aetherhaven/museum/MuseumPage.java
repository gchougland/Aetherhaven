package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.UUID;

/**
 * The town's Museum: wings on the left, the chosen wing's exhibits and reward track on the right. Selecting a missing
 * exhibit you carry donates it; one button donates everything the Museum still lacks.
 */
public final class MuseumPage extends AetherhavenInteractiveCustomUIPage<MuseumPage.Data> {
    private record Context(AetherhavenPlugin plugin, TownManager manager, TownRecord town, ItemContainer inventory) {}

    private static final int COLUMNS = 9, MAX_STEPS = 4;
    private static final String L = MuseumService.LANG + "page.";
    private static final String TILE = "Aetherhaven/MuseumExhibitTile.ui";
    private final UUID townId;
    private final boolean requireBuilding;
    private String selected;
    private Message note;
    private boolean appended;

    public MuseumPage(PlayerRef player, UUID townId, boolean requireBuilding) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.townId = townId;
        this.requireBuilding = requireBuilding;
    }

    private Context current(Ref<EntityStore> ref, Store<EntityStore> store) {
        var plugin = AetherhavenPlugin.get();
        if (plugin == null || !MuseumService.available()) return null;
        var manager = AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin);
        var town = manager.getTown(townId);
        var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        if (town == null || inventory == null || !town.hasMemberOrOwner(playerRef.getUuid())) return null;
        if (requireBuilding && !MuseumService.hasMuseum(plugin, town)) return null;
        return new Context(plugin, manager, town, inventory);
    }

    private static Message name(MuseumWing wing) {
        return wing.nameLangKey().isEmpty() ? Message.raw(wing.id()) : Message.translation(wing.nameLangKey());
    }

    /** The wing's own icon, or its first exhibit when that icon's item does not exist on this server. */
    private static String icon(MuseumWing wing) {
        return !wing.iconItemId().isEmpty() && Item.getAssetMap().getAsset(wing.iconItemId()) != null
            ? wing.iconItemId() : wing.exhibits().getFirst().itemId();
    }

    @Override public void build(Ref<EntityStore> ref, UICommandBuilder b, UIEventBuilder e, Store<EntityStore> store) {
        fill(ref, b, e, store);
    }

    /** Draws the whole page. False when the page had to close instead. */
    private boolean fill(Ref<EntityStore> ref, UICommandBuilder b, UIEventBuilder e, Store<EntityStore> store) {
        var c = current(ref, store);
        if (c == null) { close(); return false; }
        if (!appended) {
            b.append("Aetherhaven/MuseumPage.ui"); appended = true;
            for (String action : List.of("DonateAll", "Refresh"))
                e.addEventBinding(CustomUIEventBindingType.Activating, "#" + action, EventData.of("Action", action), false);
        }
        var catalog = MuseumCatalog.current();
        var wings = catalog.wings();
        var museum = c.town().peekMuseum();
        if (selected == null || catalog.wing(selected) == null) selected = wings.isEmpty() ? null : wings.getFirst().id();

        b.set("#MuseumSummary.TextSpans", Message.translation(L + "summary")
            .param("donated", Integer.toString(MuseumPolicy.donatedTotal(museum, wings)))
            .param("total", Integer.toString(catalog.totalExhibits())));
        boolean anyToGive = false;
        b.clear("#Wings");
        for (int index = 0; index < wings.size(); index++) {
            var wing = wings.get(index);
            b.append("#Wings", "Aetherhaven/MuseumWingCard.ui");
            String card = "#Wings[" + index + "] #WingCard";
            int donated = MuseumPolicy.donatedCount(museum, wing);
            b.set(card + " #WingIcon.ItemId", icon(wing));
            b.set(card + " #WingName.TextSpans", name(wing));
            b.set(card + " #WingCount.Text", donated + " / " + wing.exhibits().size());
            b.set(card + " #WingBar.Value", MuseumPolicy.progress(museum, wing));
            b.set(card + " #WingChosen.Visible", wing.id().equals(selected));
            b.set(card + ".TooltipTextSpans", wing.descriptionLangKey().isEmpty() ? name(wing) : Message.translation(wing.descriptionLangKey()));
            e.addEventBinding(CustomUIEventBindingType.Activating, card, EventData.of("Action", "Wing").append("Key", wing.id()), false);
            anyToGive |= !MuseumPolicy.donatable(museum, wing, id -> InventoryMaterials.count(c.inventory(), id)).isEmpty();
        }
        drawWing(b, e, c, catalog.wing(selected));
        b.set("#DonateAll.Disabled", !anyToGive);
        b.set("#MuseumNote.TextSpans", note != null ? note : Message.translation(L + "note.intro"));
        return true;
    }

    private void drawWing(UICommandBuilder b, UIEventBuilder e, Context c, MuseumWing wing) {
        b.clear("#Exhibits");
        b.clear("#Rewards");
        if (wing == null) {
            b.set("#WingTitle.Text", ""); b.set("#WingBlurb.Text", ""); b.set("#WingProgressText.Text", "");
            b.set("#WingProgress.Value", 0f);
            return;
        }
        var museum = c.town().peekMuseum();
        int donated = MuseumPolicy.donatedCount(museum, wing);
        b.set("#WingBigIcon.ItemId", icon(wing));
        b.set("#WingTitle.TextSpans", name(wing));
        b.set("#WingBlurb.TextSpans", wing.descriptionLangKey().isEmpty() ? Message.raw("") : Message.translation(wing.descriptionLangKey()));
        b.set("#WingProgressText.Text", donated + " / " + wing.exhibits().size());
        b.set("#WingProgress.Value", MuseumPolicy.progress(museum, wing));
        for (int index = 0; index < wing.exhibits().size(); index++) {
            var exhibit = wing.exhibits().get(index);
            if (index % COLUMNS == 0) b.append("#Exhibits", "Aetherhaven/MuseumExhibitRow.ui");
            String row = "#Exhibits[" + index / COLUMNS + "]";
            b.append(row, TILE);
            String tile = row + "[" + index % COLUMNS + "] #Tile";
            var donation = museum == null ? null : museum.donation(wing.id(), exhibit.itemId());
            boolean held = donation == null && InventoryMaterials.count(c.inventory(), exhibit.itemId()) > 0;
            var item = UiMaterialLabels.itemNameMessage(exhibit.itemId());
            b.set(tile + " #TileIcon.ItemId", exhibit.itemId());
            b.set(tile + " #TileMissing.Visible", donation == null && !held);
            b.set(tile + " #TileHeld.Visible", held);
            b.set(tile + ".TooltipTextSpans", donation != null
                ? donation.donor().isEmpty() ? Message.translation(L + "tooltip.donatedUnknown").param("item", item)
                    : Message.translation(L + "tooltip.donated").param("item", item).param("donor", donation.donor())
                : held ? Message.translation(L + "tooltip.held").param("item", item)
                : exhibit.hintLangKey() == null ? Message.translation(L + "tooltip.missingNoHint")
                : Message.translation(L + "tooltip.missing").param("hint", Message.translation(exhibit.hintLangKey())));
            e.addEventBinding(CustomUIEventBindingType.Activating, tile, EventData.of("Action", "Exhibit").append("Key", exhibit.itemId()), false);
        }
        var state = museum == null ? null : museum.peekWing(wing.id());
        for (int index = 0; index < Math.min(MAX_STEPS, wing.rewards().size()); index++) {
            var reward = wing.rewards().get(index);
            b.append("#Rewards", "Aetherhaven/MuseumRewardStep.ui");
            String step = "#Rewards[" + index + "] #Step";
            int needed = MuseumPolicy.neededFor(wing, reward);
            boolean paid = state != null && state.paid(reward.atCount());
            boolean ready = !paid && donated >= needed;
            String count = Integer.toString(needed);
            b.set(step + " #StepAt.TextSpans", Message.translation(L + "step.at").param("count", count));
            b.set(step + " #StepState.TextSpans", paid ? Message.translation(L + "step.given") : ready ? Message.translation(L + "step.collect") : Message.raw(""));
            b.set(step + " #StepReady.Visible", ready);
            b.set(step + " #StepCoin.Visible", reward.goldCoins() > 0);
            b.set(step + " #StepCoin.ItemId", GoldCoinPayment.coinItemId());
            b.set(step + " #StepCoinCount.Text", reward.goldCoins() > 0 ? Integer.toString(reward.goldCoins()) : "");
            var first = reward.items().isEmpty() ? null : reward.items().getFirst();
            b.set(step + " #StepItem.Visible", first != null);
            b.set(step + " #StepItem.ItemId", first == null ? GoldCoinPayment.coinItemId() : first.itemId());
            b.set(step + " #StepItemCount.Text", first == null ? "" : Integer.toString(first.count()));
            b.set(step + ".TooltipTextSpans", Message.translation(L + (paid ? "tooltip.rewardPaid" : ready ? "tooltip.rewardReady" : "tooltip.rewardLocked")).param("count", count));
            e.addEventBinding(CustomUIEventBindingType.Activating, step, EventData.of("Action", "Step").append("Key", Integer.toString(reward.atCount())), false);
        }
    }

    @Override public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        var c = current(ref, store);
        if (c == null || data.action == null) { close(); return; }
        note = null;
        World world = store.getExternalData().getWorld();
        var wing = MuseumCatalog.current().wing(selected);
        switch (data.action) {
            case "Wing" -> { if (MuseumCatalog.current().wing(data.key) != null) selected = data.key; }
            case "Exhibit" -> { if (wing != null && data.key != null) exhibit(world, ref, store, c, wing, data.key); }
            case "Step" -> { if (wing != null) collect(world, ref, store, c, wing, data.key); }
            case "DonateAll" -> {
                var given = MuseumService.donateAll(world, store, ref, playerRef, c.manager(), c.town());
                note = given.isEmpty() ? Message.translation(L + "note.nothing")
                    : given.size() == 1 ? Message.translation(L + "note.donated").param("item", UiMaterialLabels.itemNameMessage(given.getFirst()))
                    : Message.translation(L + "note.donatedMany").param("count", Integer.toString(given.size()));
            }
            default -> {}
        }
        var b = new UICommandBuilder(); var e = new UIEventBuilder();
        if (fill(ref, b, e, store)) sendUpdate(b, e, false);
    }

    private void exhibit(World world, Ref<EntityStore> ref, Store<EntityStore> store, Context c, MuseumWing wing, String itemId) {
        var shown = wing.exhibit(itemId);
        if (shown == null) return;
        var item = UiMaterialLabels.itemNameMessage(itemId);
        var museum = c.town().peekMuseum();
        var donation = museum == null ? null : museum.donation(wing.id(), itemId);
        if (donation != null) {
            note = donation.donor().isEmpty() ? Message.translation(L + "tooltip.donatedUnknown").param("item", item)
                : Message.translation(L + "note.onShow").param("item", item).param("donor", donation.donor());
            return;
        }
        var outcome = MuseumService.donate(world, store, ref, playerRef, c.manager(), c.town(), wing, itemId);
        note = switch (outcome.refusal()) {
            case NONE -> Message.translation(L + (outcome.rewardWaiting() ? "note.donatedRewardWaits"
                : outcome.rewardsPaid() > 0 ? "note.donatedReward" : "note.donated")).param("item", item);
            case ALREADY_SHOWN -> Message.translation(L + "note.alreadyShown");
            case NOT_AN_EXHIBIT -> Message.translation(L + "note.notHeld");
            case NOT_HELD -> shown.hintLangKey() == null ? Message.translation(L + "note.noHint")
                : Message.translation(L + "note.hint").param("hint", Message.translation(shown.hintLangKey()));
        };
    }

    private void collect(World world, Ref<EntityStore> ref, Store<EntityStore> store, Context c, MuseumWing wing, String key) {
        var payout = MuseumService.payDue(world, store, ref, playerRef, c.manager(), c.town(), wing, true);
        var museum = c.town().peekMuseum();
        var state = museum == null ? null : museum.peekWing(wing.id());
        int step;
        try { step = key == null ? -1 : Integer.parseInt(key); } catch (NumberFormatException invalid) { step = -1; }
        note = payout.paid() == 0 && !payout.waiting() && state != null && state.paid(step) ? Message.translation(L + "note.rewardGiven")
            : payout.paid() > 0 ? Message.translation(L + "note.reward")
            : payout.waiting() ? Message.translation(L + "note.rewardFull")
            : Message.translation(L + "note.rewardNotYet");
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key).add().build();
        String action, key;
    }
}
