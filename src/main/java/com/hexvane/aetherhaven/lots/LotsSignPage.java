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
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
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
    /** Every line on this page comes from this bundle. */
    static final String LANG = "aetherhaven_lots.page.";
    private static final int WINDOW_WIDTH = 940;
    private static final int WINDOW_HEIGHT_MANAGER = 660;
    private static final int WINDOW_HEIGHT_VISITOR = 704;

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
    private Message note = Message.raw("");
    /** The offer this player was last shown ({@link LotRules#offerKey}); a press on anything else is refused. */
    private String shownOffer = "";
    private boolean appended;

    private final boolean diamond;

    private LotsSignPage(@Nonnull PlayerRef player, int x, int y, int z, int defaultFacing) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Data.CODEC);
        var styles = com.hexvane.aetherhaven.ui.PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(player);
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
        if (bt == null || !LotsConstants.isLotSign(bt)) {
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
        if (bt == null || !LotsConstants.isLotSign(bt) || here == null || uuid == null) {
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
            b.append(diamond ? "Aetherhaven/LotsSignPage_Diamond.ui" : "Aetherhaven/LotsSignPage.ui");
            appended = true;
            for (String action : List.of(
                "WidthDown", "WidthUp", "DepthDown", "DepthUp", "AboveDown", "AboveUp", "BelowDown", "BelowUp",
                "OfferPrivate", "OfferSale", "OfferRent", "Turn", "PriceDownBig", "PriceDown", "PriceUp", "PriceUpBig",
                "Save", "Evict", "Remove", "Take", "GiveBack", "Bounds")) {
                e.addEventBinding(CustomUIEventBindingType.Activating, "#" + action, EventData.of("Action", action), false);
            }
            fixedWords(b);
        }
        Lot saved = c.saved();
        boolean held = saved != null && saved.hasHolder();
        boolean editing = c.manager() && !held;
        ensureDraft(saved);
        Lot view = editing ? draft : saved;
        String townName = c.town().getDisplayName();
        if (diamond) {
            b.set("#LotTown.Text", townName);
        }
        long today = VillagerReputationService.currentGameEpochDay(store);

        boolean rentOffer = view != null && Lot.OFFER_RENT.equals(view.getOffer());
        boolean privateOffer = view == null || Lot.OFFER_PRIVATE.equals(view.getOffer());
        // The sign in the world shows a held lot, too; a sign left stale by a restart or an unloaded chunk is put right here.
        LotSignState.sync(c.world(), x, y, z, held);
        String state;
        if (view == null) {
            state = "state.notSetUp";
        } else if (held) {
            state = saved.isRented() ? "state.rented" : "state.sold";
        } else if (privateOffer) {
            state = "state.private";
        } else {
            state = rentOffer ? "state.forRent" : "state.forSale";
        }
        b.set("#LotState.TextSpans", text(state));
        b.set("#LotSize.TextSpans", view == null
            ? text("size.none").param("town", townName)
            : text("size").param("width", Integer.toString(view.getWidth())).param("depth", Integer.toString(view.getDepth()))
                .param("down", Integer.toString(view.getDown())).param("up", Integer.toString(view.getUp())).param("town", townName));
        b.set("#PriceBox.Visible", !privateOffer);
        b.set("#PriceText.Text", view == null ? "" : Integer.toString(view.getPrice()));
        b.set("#PriceKind.TextSpans", text(rentOffer ? "priceKind.rent" : "priceKind.sale"));

        Message holderLine = Message.raw("");
        if (held) {
            List<Message> parts = new java.util.ArrayList<>();
            parts.add(text("holder.heldBy").param("name", saved.getHolderName()));
            if (saved.isRented()) {
                long days = LotRules.paidDaysLeft(saved, today);
                parts.add(days > 1 ? text("holder.paidDays").param("days", Long.toString(days))
                    : days == 1 ? text("holder.paidDay") : text("holder.due"));
                if (saved.getMissedWeeks() > 0) {
                    parts.add(text("holder.missed"));
                }
            }
            holderLine = spaced(parts);
        } else if (view != null) {
            holderLine = text("holder.nobody");
        }
        b.set("#HolderLine.TextSpans", holderLine);

        b.set("#ManagePanel.Visible", c.manager());
        b.set("#OfferPanel.Visible", !c.manager());
        Anchor window = new Anchor();
        window.setWidth(Value.of(WINDOW_WIDTH));
        window.setHeight(Value.of(c.manager() ? WINDOW_HEIGHT_MANAGER : WINDOW_HEIGHT_VISITOR));
        b.setObject("#LotsWindow.Anchor", window);
        if (c.manager()) {
            Lot shown = view != null ? view : draft;
            boolean priced = editing && !Lot.OFFER_PRIVATE.equals(shown.getOffer());
            b.set("#ManageTitle.TextSpans", text(held ? "manage.held" : "manage.title"));
            b.set("#WidthValue.Text", Integer.toString(shown.getWidth()));
            b.set("#DepthValue.Text", Integer.toString(shown.getDepth()));
            b.set("#AboveValue.Text", Integer.toString(shown.getUp()));
            b.set("#BelowValue.Text", Integer.toString(shown.getDown()));
            b.set("#PriceValue.Text", Integer.toString(shown.getPrice()));
            b.set("#AskLabel.TextSpans", text(Lot.OFFER_RENT.equals(shown.getOffer()) ? "ask.rent" : "ask.sale"));
            for (String id : List.of(
                "WidthDown", "WidthUp", "DepthDown", "DepthUp", "AboveDown", "AboveUp", "BelowDown", "BelowUp", "Save")) {
                b.set("#" + id + ".Disabled", !editing);
            }
            b.set("#Turn.Disabled", !editing);
            b.set("#TurnText.Visible", editing);
            b.set("#TurnTextOff.Visible", !editing);
            for (String id : List.of("PriceDownBig", "PriceDown", "PriceUp", "PriceUpBig")) {
                b.set("#" + id + ".Disabled", !priced);
            }
            // Disabled means "cannot press" only. The chosen offer stays pressable (pressing it changes nothing) and
            // is shown by yellow paper and a maroon bar, which still show while the buttons are locked.
            b.set("#OfferPrivate.Disabled", !editing);
            b.set("#OfferPrivateText.Visible", editing);
            b.set("#OfferPrivateTextOff.Visible", !editing);
            b.set("#OfferSale.Disabled", !editing);
            b.set("#OfferSaleText.Visible", editing);
            b.set("#OfferSaleTextOff.Visible", !editing);
            b.set("#OfferRent.Disabled", !editing);
            b.set("#OfferRentText.Visible", editing);
            b.set("#OfferRentTextOff.Visible", !editing);
            boolean chosePrivate = Lot.OFFER_PRIVATE.equals(shown.getOffer());
            boolean choseSale = Lot.OFFER_SALE.equals(shown.getOffer());
            boolean choseRent = Lot.OFFER_RENT.equals(shown.getOffer());
            b.set("#PrivateMark.Visible", chosePrivate);
            b.set("#PrivateChosen.Visible", chosePrivate);
            b.set("#SaleMark.Visible", choseSale);
            b.set("#SaleChosen.Visible", choseSale);
            b.set("#RentMark.Visible", choseRent);
            b.set("#RentChosen.Visible", choseRent);
            b.set("#Evict.Disabled", !held);
            b.set("#EvictText.Visible", held);
            b.set("#EvictTextOff.Visible", !held);
            b.set("#Remove.Disabled", !(saved != null && !held));
            b.set("#RemoveText.Visible", saved != null && !held);
            b.set("#RemoveTextOff.Visible", !(saved != null && !held));
        } else {
            fillOffer(b, c, ref, store, saved, held, townName);
        }
        b.set("#Bounds.Disabled", view == null);
        b.set("#BoundsText.Visible", view != null);
        b.set("#BoundsTextOff.Visible", view == null);
        b.set("#Note.TextSpans", note);
        return true;
    }

    /** The words that never change, sent once with the layout. */
    private static void fixedWords(@Nonnull UICommandBuilder b) {
        b.set("#LotsTitle.TextSpans", text("title"));
        b.set("#WidthLabel.TextSpans", text("width"));
        b.set("#DepthLabel.TextSpans", text("depth"));
        b.set("#UpLabel.TextSpans", text("up"));
        b.set("#DownLabel.TextSpans", text("down"));
        b.set("#PriceStep.TextSpans", text("priceStep"));
        b.set("#SaveText.TextSpans", text("save"));
        b.set("#GiveBackText.TextSpans", text("giveBack"));
        b.set("#PermHead.TextSpans", text("perm.head"));
        b.set("#PermBreak.TextSpans", text("perm.break"));
        b.set("#PermPlace.TextSpans", text("perm.place"));
        b.set("#PermUse.TextSpans", text("perm.use"));
        // Each quiet button has its words twice: in ink, and faded for when it cannot be pressed.
        b.set("#OfferPrivateText.TextSpans", text("offer.private"));
        b.set("#OfferPrivateTextOff.TextSpans", text("offer.private"));
        b.set("#OfferSaleText.TextSpans", text("offer.sale"));
        b.set("#OfferSaleTextOff.TextSpans", text("offer.sale"));
        b.set("#OfferRentText.TextSpans", text("offer.rent"));
        b.set("#OfferRentTextOff.TextSpans", text("offer.rent"));
        b.set("#TurnText.TextSpans", text("turn"));
        b.set("#TurnTextOff.TextSpans", text("turn"));
        b.set("#EvictText.TextSpans", text("evict"));
        b.set("#EvictTextOff.TextSpans", text("evict"));
        b.set("#RemoveText.TextSpans", text("remove"));
        b.set("#RemoveTextOff.TextSpans", text("remove"));
        b.set("#BoundsText.TextSpans", text("bounds"));
        b.set("#BoundsTextOff.TextSpans", text("bounds"));
    }

    @Nonnull
    static Message text(@Nonnull String key) {
        return Message.translation(LANG + key);
    }

    @Nonnull
    private static Message spaced(@Nonnull List<Message> parts) {
        List<Message> out = new java.util.ArrayList<>();
        for (Message part : parts) {
            if (!out.isEmpty()) {
                out.add(Message.raw(" "));
            }
            out.add(part);
        }
        return Message.join(out.toArray(Message[]::new));
    }

    private void fillOffer(
        @Nonnull UICommandBuilder b, @Nonnull Context c, @Nonnull Ref<EntityStore> ref,
        @Nonnull Store<EntityStore> store, @Nullable Lot saved, boolean held, @Nonnull String townName
    ) {
        shownOffer = LotRules.offerKey(saved);
        String title;
        Message text;
        boolean canTake = false;
        boolean mine = held && LotRules.isHolder(saved, c.uuid());
        Message takeText = text("take");
        boolean afford = false;
        if (saved == null) {
            title = "offer.notReady";
            text = text("offer.notReadyText").param("town", townName);
        } else if (mine) {
            title = "offer.yours";
            text = saved.isRented()
                ? text("offer.yoursRented").param("gold", Integer.toString(saved.getPrice()))
                : text("offer.yoursSold");
        } else if (held) {
            title = "offer.taken";
            text = text("offer.takenText").param("name", saved.getHolderName());
        } else if (!LotRules.isOnOffer(saved)) {
            title = "offer.notOffered";
            text = text("offer.privateText").param("town", townName);
        } else {
            var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
            long carried = inventory == null ? 0L : InventoryMaterials.count(inventory, GoldCoinPayment.coinItemId());
            afford = carried >= saved.getPrice();
            canTake = true;
            String gold = Integer.toString(saved.getPrice());
            if (Lot.OFFER_RENT.equals(saved.getOffer())) {
                title = "offer.forRent";
                text = text("offer.forRentText").param("gold", gold).param("carried", Long.toString(carried));
                takeText = text("take.rent").param("gold", gold);
            } else {
                title = "offer.forSale";
                text = text("offer.forSaleText").param("gold", gold).param("town", townName).param("carried", Long.toString(carried));
                takeText = text("take.buy").param("gold", gold);
            }
        }
        b.set("#OfferTitle.TextSpans", text(title));
        b.set("#OfferText.TextSpans", text);
        b.set("#Take.Visible", canTake);
        b.set("#TakeText.TextSpans", takeText);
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
        note = Message.raw("");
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
        note = text("note.unsaved");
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
            note = text(problemKey(problem)).param("max", Integer.toString(LotRules.MAX_LOTS_PER_TOWN));
            return;
        }
        lots.put(candidate);
        c.tm().updateTown(c.town());
        draft = LotRules.draftOf(candidate);
        note = text(Lot.OFFER_PRIVATE.equals(candidate.getOffer()) ? "note.savedPrivate" : "note.savedOffered");
    }

    @Nonnull
    private static String problemKey(@Nonnull LotRules.Problem problem) {
        return switch (problem) {
            case SIZE -> "problem.size";
            case PRICE -> "problem.price";
            case TOO_MANY -> "problem.tooMany";
            case OUTSIDE_TOWN -> "problem.outside";
            case OVERLAPS_PLOT -> "problem.plot";
            case OVERLAPS_LOT -> "problem.lot";
            case HELD -> "problem.held";
            case NONE -> "note.unsaved";
        };
    }

    private void remove(@Nonnull Context c) {
        Lot saved = c.saved();
        if (!c.manager() || saved == null || saved.hasHolder()) {
            return;
        }
        c.town().getLots().remove(saved.getId());
        c.tm().updateTown(c.town());
        note = text("note.removed");
    }

    private void evict(@Nonnull Context c, @Nonnull Store<EntityStore> store) {
        Lot saved = c.saved();
        if (!c.manager() || saved == null || !saved.hasHolder()) {
            return;
        }
        UUID holder = saved.getHolder();
        String name = saved.getHolderName();
        LotRules.release(saved, false);
        LotSignState.sync(c.world(), x, y, z, false);
        LotsService.log(c.town(), VillagerReputationService.currentGameEpochDay(store), LotsConstants.LOG_EVICTED, name, null);
        c.tm().updateTown(c.town());
        PlayerRef online = holder == null ? null : LotsService.findInWorld(c.world(), store, holder);
        if (online != null) {
            online.sendMessage(Message.translation(LotsConstants.KEY_EVICTED).param("town", c.town().getDisplayName()));
        }
        draft = LotRules.draftOf(saved);
        note = text("note.evicted").param("name", name == null ? "" : name);
    }

    private void giveBack(@Nonnull Context c, @Nonnull Store<EntityStore> store) {
        Lot saved = c.saved();
        if (saved == null || !LotRules.isHolder(saved, c.uuid())) {
            return;
        }
        String name = saved.getHolderName();
        LotRules.release(saved, true);
        LotSignState.sync(c.world(), x, y, z, false);
        LotsService.log(c.town(), VillagerReputationService.currentGameEpochDay(store), LotsConstants.LOG_RETURNED, name, null);
        c.tm().updateTown(c.town());
        note = text("note.gaveBack").param("town", c.town().getDisplayName());
    }

    private void take(@Nonnull Context c, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        Lot saved = c.saved();
        if (saved == null || !LotRules.isOnOffer(saved)) {
            note = text("note.notOffered");
            return;
        }
        if (!LotRules.offerIsAsShown(shownOffer, saved)) {
            // Nothing is charged for an offer the player has not read; the page refills with the new one.
            note = text("note.changed");
            return;
        }
        int price = saved.getPrice();
        var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        GoldCoinPayment.SpendBreakdown paid =
            inventory == null ? null : GoldCoinPayment.trySpendReturningBreakdown(null, inventory, price, false);
        if (paid == null) {
            note = text("note.needGold").param("gold", Integer.toString(price));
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
            note = text("note.notOffered");
            return;
        }
        c.town().addTreasuryGoldCoins(price);
        LotSignState.sync(c.world(), x, y, z, true);
        LotsService.log(c.town(), today, rent ? LotsConstants.LOG_RENTED : LotsConstants.LOG_SOLD, name, price);
        c.tm().updateTown(c.town());
        CuriosityEvents.post(
            rent ? CuriosityEvents.LOT_RENTED : CuriosityEvents.LOT_SOLD,
            c.town().getTownId(),
            c.uuid(),
            Map.of("lotId", saved.getId(), rent ? "rent" : "price", Integer.toString(price)));
        note = text(rent ? "note.rented" : "note.bought");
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
        note = text("note.bounds");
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
