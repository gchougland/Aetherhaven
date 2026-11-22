package com.hexvane.aetherhaven.lots;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.poi.tool.PoiDebugLineHelper;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3f;

/**
 * The Lot Sign's page. A town manager sets the lot up and offers it; anyone else reads the offer and may take it; the
 * holder may give it back. Every press is checked again against the saved town, never against what the page showed.
 */
public final class LotsSignPage extends AetherhavenInteractiveCustomUIPage<LotsSignPage.Data> {
    private static final double MAX_REACH_SQUARED = 144.0;
    private static final float BOUNDS_SECONDS = 15.0F;

    private record Context(
        AetherhavenPlugin plugin, World world, TownManager tm, TownRecord town, @Nullable Lot saved, UUID uuid,
        boolean manager
    ) {}

    private final int x;
    private final int y;
    private final int z;
    private final int defaultFacing;
    /** What a manager is editing; saved only by the Save button. */
    private Lot draft;
    private String note = "";
    /** The offer this player was last shown ({@link LotRules#offerKey}); a press on anything else is refused. */
    private String shownOffer = "";
    private boolean appended;

    private LotsSignPage(@Nonnull PlayerRef player, int x, int y, int z, int defaultFacing) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Data.CODEC);
        this.x = x;
        this.y = y;
        this.z = z;
        this.defaultFacing = defaultFacing;
    }

    /** Opens the page for the sign at this block, or returns null (with a chat line) when there is nothing to show. */
    @Nullable
    public static LotsSignPage create(@Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef, int x, int y, int z) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.DEEDED_LOTS)) {
            return null;
        }
        Store<EntityStore> store = ref.getStore();
        World world = store.getExternalData().getWorld();
        BlockType bt = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (bt == null || !LotsConstants.LOT_SIGN_ITEM_ID.equals(bt.getId())) {
            return null;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        if (tm.findTownContainingBlock(world.getName(), x, z) == null) {
            playerRef.sendMessage(Message.translation(LotsConstants.KEY_NOT_IN_TOWN));
            return null;
        }
        // A new lot stretches away from whoever sets it up; the page can turn it.
        int facing = 0;
        TransformComponent here = store.getComponent(ref, TransformComponent.getComponentType());
        if (here != null) {
            double dx = x + 0.5 - here.getPosition().x;
            double dz = z + 0.5 - here.getPosition().z;
            facing = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? 3 : 1) : (dz > 0 ? 0 : 2);
        }
        return new LotsSignPage(playerRef, x, y, z, facing);
    }

    @Nullable
    private Context current(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.DEEDED_LOTS)) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        BlockType bt = ChunkSectionBlockUtil.blockType(world, x, y, z);
        TransformComponent here = store.getComponent(ref, TransformComponent.getComponentType());
        UUID uuid = playerRef.getUuid();
        if (bt == null || !LotsConstants.LOT_SIGN_ITEM_ID.equals(bt.getId()) || here == null || uuid == null) {
            return null;
        }
        double dx = x + 0.5 - here.getPosition().x;
        double dy = y + 0.5 - here.getPosition().y;
        double dz = z + 0.5 - here.getPosition().z;
        if (dx * dx + dy * dy + dz * dz > MAX_REACH_SQUARED) {
            return null;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownContainingBlock(world.getName(), x, z);
        if (town == null) {
            return null;
        }
        TownLots lots = town.peekLots();
        Lot saved = lots == null ? null : lots.get(TownLots.idFor(x, y, z));
        boolean manager = LotAccessPolicy.mayManage(town, uuid);
        return new Context(plugin, world, tm, town, saved, uuid, manager);
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e,
        @Nonnull Store<EntityStore> store
    ) {
        fill(ref, b, e, store);
    }

    private void ensureDraft(@Nullable Lot saved) {
        if (draft == null) {
            draft = saved != null ? LotRules.draftOf(saved) : new Lot(x, y, z, defaultFacing);
        }
    }

    private boolean fill(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e,
        @Nonnull Store<EntityStore> store
    ) {
        Context c = current(ref, store);
        if (c == null) {
            close();
            return false;
        }
        if (!appended) {
            b.append("Aetherhaven/LotsSignPage.ui");
            appended = true;
            for (String action : List.of(
                "WidthDown", "WidthUp", "DepthDown", "DepthUp", "AboveDown", "AboveUp", "BelowDown", "BelowUp",
                "OfferPrivate", "OfferSale", "OfferRent", "Turn", "PriceDownBig", "PriceDown", "PriceUp", "PriceUpBig",
                "Save", "Evict", "Remove", "Take", "GiveBack", "Bounds")) {
                e.addEventBinding(CustomUIEventBindingType.Activating, "#" + action, EventData.of("Action", action), false);
            }
        }
        Lot saved = c.saved();
        boolean held = saved != null && saved.hasHolder();
        boolean editing = c.manager() && !held;
        ensureDraft(saved);
        Lot view = editing ? draft : saved;
        String townName = c.town().getDisplayName();
        long today = VillagerReputationService.currentGameEpochDay(store);

        boolean rentOffer = view != null && Lot.OFFER_RENT.equals(view.getOffer());
        boolean privateOffer = view == null || Lot.OFFER_PRIVATE.equals(view.getOffer());
        String state;
        if (view == null) {
            state = "NOT SET UP";
        } else if (held) {
            state = saved.isRented() ? "RENTED" : "SOLD";
        } else if (privateOffer) {
            state = "PRIVATE";
        } else {
            state = rentOffer ? "FOR RENT" : "FOR SALE";
        }
        b.set("#LotState.Text", state);
        b.set("#LotSize.Text", view == null
            ? "A lot in " + townName + ". It has not been set up yet."
            : view.getWidth() + " wide and " + view.getDepth() + " deep, from " + view.getDown() + " below the sign to "
                + view.getUp() + " above it. Part of " + townName + ".");
        b.set("#PriceBox.Visible", !privateOffer);
        b.set("#PriceText.Text", view == null ? "" : Integer.toString(view.getPrice()));
        b.set("#PriceKind.Text", rentOffer ? "gold each game week" : "gold coins");

        String holderLine = "";
        if (held) {
            holderLine = "Held by " + saved.getHolderName() + ".";
            if (saved.isRented()) {
                long days = LotRules.paidDaysLeft(saved, today);
                holderLine += days > 0 ? " Rent is paid for " + days + (days == 1 ? " more day." : " more days.")
                    : " Rent is due.";
                if (saved.getMissedWeeks() > 0) {
                    holderLine += " One missed week is owed with the next rent.";
                }
            }
        } else if (view != null) {
            holderLine = "Nobody holds this lot.";
        }
        b.set("#HolderLine.Text", holderLine);

        b.set("#ManagePanel.Visible", c.manager());
        b.set("#OfferPanel.Visible", !c.manager());
        if (c.manager()) {
            Lot shown = view != null ? view : draft;
            boolean priced = editing && !Lot.OFFER_PRIVATE.equals(shown.getOffer());
            b.set("#ManageTitle.Text", held ? "THIS LOT IS HELD. EVICT THE HOLDER TO CHANGE IT." : "SET UP THIS LOT");
            b.set("#WidthValue.Text", Integer.toString(shown.getWidth()));
            b.set("#DepthValue.Text", Integer.toString(shown.getDepth()));
            b.set("#AboveValue.Text", Integer.toString(shown.getUp()));
            b.set("#BelowValue.Text", Integer.toString(shown.getDown()));
            b.set("#PriceValue.Text", Integer.toString(shown.getPrice()));
            b.set("#AskLabel.Text", Lot.OFFER_RENT.equals(shown.getOffer()) ? "Rent each week" : "Price");
            for (String id : List.of(
                "WidthDown", "WidthUp", "DepthDown", "DepthUp", "AboveDown", "AboveUp", "BelowDown", "BelowUp", "Turn",
                "Save")) {
                b.set("#" + id + ".Disabled", !editing);
            }
            for (String id : List.of("PriceDownBig", "PriceDown", "PriceUp", "PriceUpBig")) {
                b.set("#" + id + ".Disabled", !priced);
            }
            b.set("#OfferPrivate.Disabled", !editing || Lot.OFFER_PRIVATE.equals(shown.getOffer()));
            b.set("#OfferSale.Disabled", !editing || Lot.OFFER_SALE.equals(shown.getOffer()));
            b.set("#OfferRent.Disabled", !editing || Lot.OFFER_RENT.equals(shown.getOffer()));
            // A maroon bar under the chosen offer, so the choice still shows while the buttons are locked.
            b.set("#PrivateMark.Visible", Lot.OFFER_PRIVATE.equals(shown.getOffer()));
            b.set("#SaleMark.Visible", Lot.OFFER_SALE.equals(shown.getOffer()));
            b.set("#RentMark.Visible", Lot.OFFER_RENT.equals(shown.getOffer()));
            b.set("#Evict.Disabled", !held);
            b.set("#Remove.Disabled", saved == null || held);
        } else {
            fillOffer(b, c, ref, store, saved, held, townName);
        }
        b.set("#Bounds.Disabled", view == null);
        b.set("#Note.Text", note);
        return true;
    }

    private void fillOffer(
        @Nonnull UICommandBuilder b, @Nonnull Context c, @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store, @Nullable Lot saved, boolean held, @Nonnull String townName
    ) {
        shownOffer = LotRules.offerKey(saved);
        String title;
        String text;
        boolean canTake = false;
        boolean mine = held && LotRules.isHolder(saved, c.uuid());
        String takeText = "Take this lot";
        boolean afford = false;
        if (saved == null) {
            title = "Not ready yet";
            text = "Someone who manages " + townName + " needs to set this lot up before it can be offered.";
        } else if (mine) {
            title = "This lot is yours";
            text = "Show bounds marks its edges."
                + (saved.isRented() ? " Rent of " + saved.getPrice() + " gold is collected from your pack at dawn each"
                    + " game week while you are here. A missed week is owed with the next one, and two missed weeks in a row"
                    + " return the lot to the town." : "")
                + " If you give the lot back, what you built stays and nothing is refunded.";
        } else if (held) {
            title = "This lot is taken";
            text = saved.getHolderName() + " holds this lot.";
        } else if (!LotRules.isOnOffer(saved)) {
            title = "Not on offer";
            text = townName + " keeps this lot for itself.";
        } else {
            var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
            long carried = inventory == null ? 0L : InventoryMaterials.count(inventory, GoldCoinPayment.coinItemId());
            afford = carried >= saved.getPrice();
            canTake = true;
            if (Lot.OFFER_RENT.equals(saved.getOffer())) {
                title = "For rent";
                text = "Rent this lot for " + saved.getPrice() + " gold each game week. The first week is paid now from"
                    + " your pack, and each later week is collected at dawn while you are here. Two missed weeks in a"
                    + " row return the lot to the town. You carry " + carried + " gold.";
                takeText = "Rent for " + saved.getPrice() + " gold a week";
            } else {
                title = "For sale";
                text = "Buy this lot for " + saved.getPrice() + " gold from your pack. The gold goes to the treasury of "
                    + townName + ". You carry " + carried + " gold.";
                takeText = "Buy for " + saved.getPrice() + " gold";
            }
        }
        b.set("#OfferTitle.Text", title);
        b.set("#OfferText.Text", text);
        b.set("#Take.Visible", canTake);
        b.set("#TakeText.Text", takeText);
        b.set("#Take.Disabled", !afford);
        b.set("#GiveBack.Visible", mine);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        Context c = current(ref, store);
        if (c == null || data.action == null) {
            close();
            return;
        }
        Lot saved = c.saved();
        boolean editing = c.manager() && (saved == null || !saved.hasHolder());
        ensureDraft(saved);
        note = "";
        switch (data.action) {
            case "WidthDown" -> edit(editing, d -> d.setWidth(LotRules.clampSize(d.getWidth() - 1)));
            case "WidthUp" -> edit(editing, d -> d.setWidth(LotRules.clampSize(d.getWidth() + 1)));
            case "DepthDown" -> edit(editing, d -> d.setDepth(LotRules.clampSize(d.getDepth() - 1)));
            case "DepthUp" -> edit(editing, d -> d.setDepth(LotRules.clampSize(d.getDepth() + 1)));
            case "AboveDown" -> edit(editing, d -> d.setUp(LotRules.clampUp(d.getUp() - 1)));
            case "AboveUp" -> edit(editing, d -> d.setUp(LotRules.clampUp(d.getUp() + 1)));
            case "BelowDown" -> edit(editing, d -> d.setDown(LotRules.clampDown(d.getDown() - 1)));
            case "BelowUp" -> edit(editing, d -> d.setDown(LotRules.clampDown(d.getDown() + 1)));
            case "OfferPrivate" -> edit(editing, d -> d.setOffer(Lot.OFFER_PRIVATE));
            case "OfferSale" -> edit(editing, d -> d.setOffer(Lot.OFFER_SALE));
            case "OfferRent" -> edit(editing, d -> d.setOffer(Lot.OFFER_RENT));
            case "Turn" -> edit(editing, d -> d.setFacing(d.getFacing() + 1));
            case "PriceDownBig" -> edit(editing, d -> d.setPrice(LotRules.clampPrice(d.getPrice() - 50)));
            case "PriceDown" -> edit(editing, d -> d.setPrice(LotRules.clampPrice(d.getPrice() - 5)));
            case "PriceUp" -> edit(editing, d -> d.setPrice(LotRules.clampPrice(d.getPrice() + 5)));
            case "PriceUpBig" -> edit(editing, d -> d.setPrice(LotRules.clampPrice(d.getPrice() + 50)));
            case "Save" -> save(c);
            case "Remove" -> remove(c);
            case "Evict" -> evict(c, store);
            case "Take" -> take(c, ref, store);
            case "GiveBack" -> giveBack(c, store);
            case "Bounds" -> showBounds(c);
            default -> { }
        }
        UICommandBuilder b = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        if (fill(ref, b, e, store)) {
            sendUpdate(b, e, false);
        }
    }

    private void edit(boolean editing, @Nonnull Consumer<Lot> change) {
        if (!editing || draft == null) {
            return;
        }
        change.accept(draft);
        note = "Not saved yet. Show bounds to check it, then press Save lot.";
    }

    private void save(@Nonnull Context c) {
        if (!c.manager() || draft == null) {
            return;
        }
        Lot candidate = LotRules.draftOf(draft);
        TownLots lots = c.town().getLots();
        UUID townId = c.town().getTownId();
        String worldName = c.world().getName();
        LotRules.Problem problem = LotRules.validate(
            lots,
            candidate,
            (bx, bz) -> {
                TownRecord at = c.tm().findTownContainingBlock(worldName, bx, bz);
                return at != null && townId.equals(at.getTownId());
            },
            LotsService.plotBoxes(c.town()));
        if (problem != LotRules.Problem.NONE) {
            note = problemText(problem);
            return;
        }
        lots.put(candidate);
        c.tm().updateTown(c.town());
        draft = LotRules.draftOf(candidate);
        note = "Saved. " + (Lot.OFFER_PRIVATE.equals(candidate.getOffer())
            ? "The lot is private until you offer it." : "Anyone who uses this sign can now take the lot.");
    }

    @Nonnull
    private static String problemText(@Nonnull LotRules.Problem problem) {
        return switch (problem) {
            case SIZE -> "That size is not allowed. Width and depth go from 5 to 25.";
            case PRICE -> "The price must be a multiple of five.";
            case TOO_MANY -> "This town already has " + LotRules.MAX_LOTS_PER_TOWN + " lots, the most it can hold.";
            case OUTSIDE_TOWN -> "Part of this lot lies outside the town's land. Make it smaller or turn it.";
            case OVERLAPS_PLOT -> "This lot would cover a building plot. Make it smaller, turn it or move the sign.";
            case OVERLAPS_LOT -> "This lot would cover another lot. Make it smaller, turn it or move the sign.";
            case HELD -> "Someone holds this lot. Evict them before changing it.";
            case NONE -> "";
        };
    }

    private void remove(@Nonnull Context c) {
        Lot saved = c.saved();
        if (!c.manager() || saved == null || saved.hasHolder()) {
            return;
        }
        c.town().getLots().remove(saved.getId());
        c.tm().updateTown(c.town());
        note = "The lot is removed. The sign can be set up again or broken.";
    }

    private void evict(@Nonnull Context c, @Nonnull Store<EntityStore> store) {
        Lot saved = c.saved();
        if (!c.manager() || saved == null || !saved.hasHolder()) {
            return;
        }
        UUID holder = saved.getHolder();
        String name = saved.getHolderName();
        LotRules.release(saved, false);
        LotsService.log(c.town(), VillagerReputationService.currentGameEpochDay(store), LotsConstants.LOG_EVICTED, name, null);
        c.tm().updateTown(c.town());
        PlayerRef online = holder == null ? null : LotsService.findInWorld(c.world(), store, holder);
        if (online != null) {
            online.sendMessage(Message.translation(LotsConstants.KEY_EVICTED).param("town", c.town().getDisplayName()));
        }
        draft = LotRules.draftOf(saved);
        note = name + " no longer holds this lot. It is private until you offer it again.";
    }

    private void giveBack(@Nonnull Context c, @Nonnull Store<EntityStore> store) {
        Lot saved = c.saved();
        if (saved == null || !LotRules.isHolder(saved, c.uuid())) {
            return;
        }
        String name = saved.getHolderName();
        LotRules.release(saved, true);
        LotsService.log(c.town(), VillagerReputationService.currentGameEpochDay(store), LotsConstants.LOG_RETURNED, name, null);
        c.tm().updateTown(c.town());
        note = "You gave the lot back to " + c.town().getDisplayName() + ".";
    }

    private void take(@Nonnull Context c, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        Lot saved = c.saved();
        if (saved == null || !LotRules.isOnOffer(saved)) {
            note = "This lot is not on offer.";
            return;
        }
        if (!LotRules.offerIsAsShown(shownOffer, saved)) {
            // Nothing is charged for an offer the player has not read; the page refills with the new one.
            note = "This offer has changed. Read it again before you take it.";
            return;
        }
        int price = saved.getPrice();
        var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        GoldCoinPayment.SpendBreakdown paid =
            inventory == null ? null : GoldCoinPayment.trySpendReturningBreakdown(null, inventory, price, false);
        if (paid == null) {
            note = "You need " + price + " gold coins in your pack.";
            return;
        }
        boolean rent = Lot.OFFER_RENT.equals(saved.getOffer());
        long today = VillagerReputationService.currentGameEpochDay(store);
        String name = playerRef.getUsername() == null || playerRef.getUsername().isBlank() ? "Someone" : playerRef.getUsername();
        if (!LotRules.take(saved, c.uuid(), name, today)) {
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player != null) {
                GoldCoinPayment.refund(null, player, ref, store, paid);
            }
            note = "This lot is not on offer.";
            return;
        }
        c.town().addTreasuryGoldCoins(price);
        LotsService.log(c.town(), today, rent ? LotsConstants.LOG_RENTED : LotsConstants.LOG_SOLD, name, price);
        c.tm().updateTown(c.town());
        CuriosityEvents.post(
            rent ? CuriosityEvents.LOT_RENTED : CuriosityEvents.LOT_SOLD,
            c.town().getTownId(),
            c.uuid(),
            Map.of("lotId", saved.getId(), rent ? "rent" : "price", Integer.toString(price)));
        note = rent ? "The lot is yours for a game week. Rent is collected at dawn each week."
            : "The lot is yours. You can build inside it now.";
    }

    private void showBounds(@Nonnull Context c) {
        Lot saved = c.saved();
        boolean editing = c.manager() && (saved == null || !saved.hasHolder());
        Lot view = editing ? draft : saved;
        if (view == null || !LotRules.sizeIsValid(view)) {
            return;
        }
        LotBox box = view.box();
        double[] xs = {box.minX(), box.maxX() + 1.0};
        double[] ys = {box.minY(), box.maxY() + 1.0};
        double[] zs = {box.minZ(), box.maxZ() + 1.0};
        for (int a = 0; a < 2; a++) {
            for (int k = 0; k < 2; k++) {
                line(xs[0], ys[a], zs[k], xs[1], ys[a], zs[k], DebugUtils.COLOR_CYAN);
                line(xs[a], ys[0], zs[k], xs[a], ys[1], zs[k], DebugUtils.COLOR_CYAN);
                line(xs[a], ys[k], zs[0], xs[a], ys[k], zs[1], DebugUtils.COLOR_CYAN);
            }
        }
        // The outline at the sign's own height, where a player looks first.
        double ground = view.getSignY() + 0.05;
        for (int a = 0; a < 2; a++) {
            line(xs[0], ground, zs[a], xs[1], ground, zs[a], DebugUtils.COLOR_YELLOW);
            line(xs[a], ground, zs[0], xs[a], ground, zs[1], DebugUtils.COLOR_YELLOW);
        }
        note = "The lot's edges are marked for a few moments. Close this page to look.";
    }

    private void line(double ax, double ay, double az, double bx, double by, double bz, @Nonnull Vector3f color) {
        PoiDebugLineHelper.addLineToPlayer(playerRef, ax, ay, az, bx, by, bz, color, 0.06, BOUNDS_SECONDS, DebugUtils.FLAG_NONE);
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .build();
        String action;
    }
}
