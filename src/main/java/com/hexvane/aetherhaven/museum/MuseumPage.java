package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPlayerResolution;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * The Curator's ledger: a catalogue of the town's Museum. Wings on the left with a count and a bar; the chosen wing's
 * exhibits as cards (dimmed with a hint while missing, donor and day once given) and its reward steps. Nothing is
 * donated here: finds go onto their displays in the galleries. The only action is collecting a reward that waited
 * because the pack was full.
 */
public final class MuseumPage extends AetherhavenInteractiveCustomUIPage<MuseumPage.Data> {
    private record Context(AetherhavenPlugin plugin, TownManager manager, TownRecord town, boolean member, boolean inTownWorld) {}

    private static final int COLUMNS = 2, MAX_STEPS = 4, MAX_ARRIVALS = 5;
    static final String L = "aetherhaven_museum_ledger.";
    private final UUID townId;
    private final boolean diamond;

    private String ledgerDocument(String part) {
        return "Aetherhaven/MuseumLedger" + part + (diamond ? "_Diamond.ui" : ".ui");
    }

    private final boolean requireBuilding;
    /** True when opened from the ledger inside the town's galleries, which guests may read. */
    private final boolean guestsMayRead;
    private String selected;
    private Message note;
    private boolean appended;

    public MuseumPage(PlayerRef player, UUID townId, boolean requireBuilding) {
        this(player, townId, requireBuilding, false);
    }

    public MuseumPage(PlayerRef player, UUID townId, boolean requireBuilding, boolean guestsMayRead) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.townId = townId;
        var styles = com.hexvane.aetherhaven.ui.PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(player);
        this.requireBuilding = requireBuilding;
        this.guestsMayRead = guestsMayRead;
    }

    /** Lets the Ledger block inside a town's galleries open this page for that town. */
    public static void register(@Nonnull AetherhavenPlugin core) {
        OpenCustomUIInteraction.registerCustomPageSupplier(core, MuseumPage.class, MuseumLedgerRules.PAGE_ID, (ref, accessor, player, context) -> {
            if (!MuseumService.available()) return null;
            var world = ref.getStore().getExternalData().getWorld();
            UUID inside = MuseumLedgerRules.townIdFromWorldName(world.getName());
            if (inside != null) {
                // Checked here, not in build(): this runs inside the interaction tick, where closing a page is unsafe.
                if (AetherhavenWorldRegistries.getTownAcrossWorlds(inside, null) == null) {
                    player.sendMessage(Message.translation(MuseumService.LANG + "chat.noTown"));
                    return null;
                }
                return new MuseumPage(player, inside, false, true);
            }
            // A ledger placed outside any galleries reads the player's own town there, as the Curator does.
            var town = TownPlayerResolution.resolveActiveTown(world, ref.getStore(), ref, AetherhavenWorldRegistries.getOrCreateTownManager(world, core));
            if (town == null || !town.hasMemberOrOwner(player.getUuid())) {
                player.sendMessage(Message.translation(MuseumService.LANG + "chat.noTown"));
                return null;
            }
            return new MuseumPage(player, town.getTownId(), false, false);
        });
    }

    private Context current(Ref<EntityStore> ref, Store<EntityStore> store) {
        var plugin = AetherhavenPlugin.get();
        if (plugin == null || !MuseumService.available()) return null;
        // Looked up in every loaded world, never by making a town manager for the galleries' own world.
        var town = AetherhavenWorldRegistries.getTownAcrossWorlds(townId, null);
        if (town == null) return null;
        boolean member = town.hasMemberOrOwner(playerRef.getUuid());
        if (!member && !guestsMayRead) return null;
        if (requireBuilding && !MuseumService.hasMuseum(plugin, town)) return null;
        boolean inTownWorld = store.getExternalData().getWorld().getName().equals(town.getWorldName());
        return new Context(plugin, AetherhavenWorldRegistries.townManagerForTown(town), town, member, inTownWorld);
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
        if (!appended) { b.append(ledgerDocument("")); appended = true; }
        var catalog = MuseumCatalog.current();
        var wings = catalog.wings();
        var museum = c.town().peekMuseum();
        if (selected == null || catalog.wing(selected) == null) selected = wings.isEmpty() ? null : wings.getFirst().id();

        if (diamond) {
            b.set("#LedgerMuseumName.TextSpans", Message.translation("aetherhaven_museum_ui.hud.museumName").param("town", c.town().getDisplayName()));
            b.set("#LedgerCollection.TextSpans", Message.translation(L + "collection"));
        }
        int total = MuseumPolicy.donatedTotal(museum, wings);
        b.set("#LedgerSummary.TextSpans", Message.translation(L + "summary")
            .param("donated", Integer.toString(total)).param("total", Integer.toString(catalog.totalExhibits())));
        b.set("#LedgerCount.Value", MuseumLedgerRules.fraction(total, catalog.totalExhibits()));
        b.set("#LedgerTitle.TextSpans", Message.translation(L + "title"));
        b.set("#WingsHead.TextSpans", Message.translation(L + "wings"));
        b.set("#LedgerHowTo.TextSpans", Message.translation(L + "howTo"));
        // m2-box6: today's rate of the Patrons' Box and what waits in it, in one line.
        int patronsDaily = MuseumPatronsBox.daily(museum);
        b.set("#LedgerPatrons.Visible", true);
        b.set("#PatronsCoin.ItemId", GoldCoinPayment.coinItemId());
        b.set("#PatronsText.TextSpans", patronsDaily > 0
            ? Message.translation("aetherhaven_museum_box.ledger").param("daily", Integer.toString(patronsDaily))
                .param("coins", Integer.toString(museum == null ? 0 : museum.patronsCoins()))
            : Message.translation("aetherhaven_museum_box.ledgerNone"));
        b.set("#RewardsTitle.TextSpans", Message.translation(L + "rewards"));
        drawLeftFoot(b, store, museum);
        b.clear("#Wings");
        for (int index = 0; index < wings.size(); index++) {
            var wing = wings.get(index);
            b.append("#Wings", ledgerDocument("Wing"));
            String card = "#Wings[" + index + "] #WingCard";
            int donated = MuseumPolicy.donatedCount(museum, wing);
            b.set(card + " #WingIcon.ItemId", icon(wing));
            b.set(card + " #WingName.TextSpans", name(wing));
            b.set(card + " #WingCount.Text", donated + " / " + wing.exhibits().size());
            b.set(card + " #WingBar.Value", MuseumPolicy.progress(museum, wing));
            b.set(card + " #WingDone.Visible", donated >= wing.exhibits().size());
            b.set(card + " #WingDone.TextSpans", Message.translation(L + "complete"));
            if (diamond) {
                b.set(card + " #WingBar.Visible", !wing.id().equals(selected));
                b.set(card + " #WingSelectedBar.Visible", wing.id().equals(selected));
                b.set(card + " #WingSelectedBar.Value", MuseumPolicy.progress(museum, wing));
            }
            b.set(card + " #WingChosen.Visible", wing.id().equals(selected));
            b.set(card + ".TooltipTextSpans", wing.descriptionLangKey().isEmpty() ? name(wing) : Message.translation(wing.descriptionLangKey()));
            e.addEventBinding(CustomUIEventBindingType.Activating, card, EventData.of("Action", "Wing").append("Key", wing.id()), false);
        }
        var wing = catalog.wing(selected);
        drawWing(b, e, c, wing);
        // Go to room: only inside this town's own galleries, and only when the plan has a room of the chosen wing.
        String roomId = wing == null ? null : roomOf(wing.id());
        boolean go = roomId != null && townId.equals(MuseumLedgerRules.townIdFromWorldName(store.getExternalData().getWorld().getName()));
        b.set("#LedgerGo.Visible", go);
        if (go) {
            b.set("#LedgerGoText.TextSpans", Message.translation(L + "go"));
            e.addEventBinding(CustomUIEventBindingType.Activating, "#LedgerGo", EventData.of("Action", "Go").append("Key", roomId), false);
        }
        b.set("#LedgerNote.TextSpans", note != null ? note
            : total == 0 ? Message.translation(L + "note.empty")
            : wing != null && MuseumPolicy.donatedCount(museum, wing) >= wing.exhibits().size()
                ? Message.translation(L + "note.complete").param("wing", name(wing))
            : Message.raw(""));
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
            if (index % COLUMNS == 0) b.append("#Exhibits", "Aetherhaven/MuseumLedgerRow.ui");
            String row = "#Exhibits[" + index / COLUMNS + "]";
            b.append(row, ledgerDocument("Exhibit"));
            String card = row + "[" + index % COLUMNS + "] #Card";
            var donation = museum == null ? null : museum.donation(wing.id(), exhibit.itemId());
            b.set(card + " #ExIcon.ItemId", exhibit.itemId());
            b.set(card + " #ExDim.Visible", donation == null);
            b.set(card + " #ExName.TextSpans", UiMaterialLabels.itemNameMessage(exhibit.itemId()));
            b.set(card + " #ExHint.Visible", donation == null);
            b.set(card + " #ExGiven.Visible", donation != null);
            if (donation == null) {
                b.set(card + " #ExHint.TextSpans", exhibit.hintLangKey() == null
                    ? Message.translation(L + "missingNoHint") : Message.translation(exhibit.hintLangKey()));
            } else {
                b.set(card + " #ExGiven.TextSpans", given(donation));
            }
        }
        var state = museum == null ? null : museum.peekWing(wing.id());
        int shown = Math.min(MAX_STEPS, wing.rewards().size());
        var needed = new ArrayList<Integer>();
        var paid = new ArrayList<Boolean>();
        for (int index = 0; index < shown; index++) {
            var reward = wing.rewards().get(index);
            // Through the frozen helpers only (contract 6): a fraction-only step is stored as its paidStep().
            needed.add(MuseumLedgerRules.neededFor(reward.dueCount(), wing.exhibits().size(), count -> reward.due(count, wing.exhibits().size())));
            paid.add(state != null && state.paid(reward.paidStep()));
        }
        var states = MuseumLedgerRules.stepStates(needed, paid, donated);
        for (int index = 0; index < shown; index++) {
            var reward = wing.rewards().get(index);
            var stepState = states.get(index);
            b.append("#Rewards", ledgerDocument("Step"));
            String step = "#Rewards[" + index + "] #Step";
            String count = Integer.toString(needed.get(index));
            b.set(step + " #StepAt.TextSpans", Message.translation(L + "step.at").param("count", count));
            b.set(step + " #StepState.TextSpans", stepState == MuseumLedgerRules.StepState.LATER ? Message.raw("")
                : Message.translation(L + "step." + stepState.name().toLowerCase(java.util.Locale.ROOT)));
            b.set(step + " #StepPaid.Visible", stepState == MuseumLedgerRules.StepState.PAID);
            b.set(step + " #StepCoin.Visible", reward.goldCoins() > 0);
            b.set(step + " #StepCoin.ItemId", GoldCoinPayment.coinItemId());
            b.set(step + " #StepCoinCount.Text", reward.goldCoins() > 0 ? Integer.toString(reward.goldCoins()) : "");
            var first = reward.items().isEmpty() ? null : reward.items().getFirst();
            b.set(step + " #StepItem.Visible", first != null);
            // The iron frames go with their icons, so a step without an item shows no empty frame.
            b.set(step + " #StepCoinSlot.Visible", reward.goldCoins() > 0);
            b.set(step + " #StepItemSlot.Visible", first != null);
            b.set(step + " #StepItem.ItemId", first == null ? GoldCoinPayment.coinItemId() : first.itemId());
            b.set(step + " #StepItemCount.Text", first == null ? "" : Integer.toString(first.count()));
            boolean collectHere = stepState == MuseumLedgerRules.StepState.READY && c.member() && c.inTownWorld();
            if (diamond) b.set(step + " #StepReady.Visible", collectHere);
            String tip = stepState == MuseumLedgerRules.StepState.READY && !collectHere ? "tooltip.readyInTown"
                : "tooltip." + stepState.name().toLowerCase(java.util.Locale.ROOT);
            b.set(step + ".TooltipTextSpans", Message.translation(L + tip).param("count", count));
            if (collectHere)
                e.addEventBinding(CustomUIEventBindingType.Activating, step, EventData.of("Action", "Collect"), false);
        }
    }

    /** The first room of the plan that shows this wing, or null. */
    private static String roomOf(String wingId) {
        for (var room : MuseumPlanGenerator.current().rooms()) {
            if (room.wingId().equals(wingId)) return room.id();
        }
        return null;
    }

    /** The foot of the left page: the Wanted line (MuseumWanted), the five newest arrivals, pieces in storage. */
    private void drawLeftFoot(UICommandBuilder b, Store<EntityStore> store, TownMuseum museum) {
        var catalog = MuseumCatalog.current();
        String wanted = MuseumWanted.wanted(townId, museum, MuseumWanted.homeDay(townId, VillagerReputationService.currentGameEpochDay(store)));
        int colon = wanted == null ? -1 : wanted.indexOf(':');
        var wantedWing = colon > 0 ? catalog.wing(wanted.substring(0, colon)) : null;
        var wantedExhibit = wantedWing == null ? null : wantedWing.exhibit(wanted.substring(colon + 1));
        b.set("#LedgerWanted.Visible", wantedExhibit != null);
        if (wantedExhibit != null) {
            b.set("#WantedHead.TextSpans", Message.translation(L + "wanted"));
            b.set("#WantedIcon.ItemId", wantedExhibit.itemId());
            b.set("#WantedText.TextSpans", Message.translation(L + "wanted.line").param("item", UiMaterialLabels.itemNameMessage(wantedExhibit.itemId()))
                .param("hint", wantedExhibit.hintLangKey() == null ? Message.translation(L + "missingNoHint") : Message.translation(wantedExhibit.hintLangKey())));
        }
        var newest = MuseumLedgerRules.newest(arrivals(museum, catalog), MAX_ARRIVALS);
        b.set("#LedgerArrivals.Visible", !newest.isEmpty());
        b.clear("#Arrivals");
        if (!newest.isEmpty()) {
            b.set("#ArrivalsHead.TextSpans", Message.translation(L + "arrivals"));
            for (int index = 0; index < newest.size(); index++) {
                b.append("#Arrivals", ledgerDocument("Arrival"));
                b.set("#Arrivals[" + index + "] #ArrivalIcon.ItemId", newest.get(index));
            }
        }
        int stored = MuseumPlanGenerator.current().inStorage().size();
        b.set("#LedgerStorage.Visible", stored > 0);
        if (stored > 0) b.set("#LedgerStorage.TextSpans", Message.translation(L + "storage").param("count", Integer.toString(stored)));
    }

    /** Every record that has an exhibit on this server, as (day, item id); a record without a day counts as day 0. */
    private static java.util.List<MuseumLedgerRules.Arrival> arrivals(TownMuseum museum, MuseumCatalog catalog) {
        var out = new ArrayList<MuseumLedgerRules.Arrival>();
        if (museum == null) return out;
        for (var wing : catalog.wings()) {
            var state = museum.peekWing(wing.id());
            if (state == null) continue;
            for (var entry : state.donated().entrySet()) {
                if (!wing.has(entry.getKey())) continue;
                Long day = entry.getValue() == null ? null : entry.getValue().day();
                out.add(new MuseumLedgerRules.Arrival(day == null ? 0L : day, entry.getKey()));
            }
        }
        return out;
    }

    private static Message given(TownMuseum.Donation donation) {
        if (donation.donor().isEmpty()) return Message.translation(L + "givenUnknown");
        Long day = donation.day();
        return day == null ? Message.translation(L + "givenNoDay").param("donor", donation.donor())
            : Message.translation(L + "given").param("donor", donation.donor()).param("day", AetherhavenCalendar.formatDateFromEpochDay(day));
    }

    @Override public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        var c = current(ref, store);
        if (c == null || data.action == null) { close(); return; }
        note = null;
        var wing = MuseumCatalog.current().wing(selected);
        switch (data.action) {
            case "Wing" -> { if (MuseumCatalog.current().wing(data.key) != null) selected = data.key; }
            case "Collect" -> { if (wing != null) collect(ref, store, c, wing); }
            case "Go" -> {
                if (data.key != null && MuseumScreenUse.travel(store.getExternalData().getWorld(), ref, playerRef, townId, data.key)) { close(); return; }
            }
            default -> {}
        }
        var b = new UICommandBuilder(); var e = new UIEventBuilder();
        if (fill(ref, b, e, store)) sendUpdate(b, e, false);
    }

    private void collect(Ref<EntityStore> ref, Store<EntityStore> store, Context c, MuseumWing wing) {
        if (!c.member() || c.manager() == null) { note = Message.translation(L + "note.guest"); return; }
        var world = store.getExternalData().getWorld();
        // Paying saves the town and befriends the Curator, both in the town's own world. From the galleries' world
        // that would write the town from another world's thread and lose the Curator's friendship, so it waits.
        if (!world.getName().equals(c.town().getWorldName())) { note = Message.translation(L + "note.collectInTown"); return; }
        var payout = MuseumService.payDue(world, store, ref, playerRef, c.manager(), c.town(), wing, true);
        note = payout.paid() > 0 ? Message.translation(L + "note.reward")
            : payout.waiting() ? Message.translation(L + "note.rewardFull")
            : Message.translation(L + "note.rewardNone");
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key).add().build();
        String action, key;
    }
}
