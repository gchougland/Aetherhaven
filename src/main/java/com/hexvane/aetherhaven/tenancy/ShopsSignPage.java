package com.hexvane.aetherhaven.tenancy;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.lots.LotAccessPolicy;
import com.hexvane.aetherhaven.post.Custody;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hexvane.aetherhaven.ui.ShowsTownGold;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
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
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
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
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The Shop Sign's page. A town manager lets the shop (private or for rent, at a price in steps of 5); a visitor reads
 * the offer and rents it; the tenant sets the hours, sees the takings, pays rent ahead or gives the shop back; and any
 * player whose shop goods are held in custody takes them here. Every press is checked again against the saved town.
 * Prices of goods are the catalog's, as in every other shop, so nothing here sets them (owner's ruling, 2026-11-25).
 */
public final class ShopsSignPage extends AetherhavenInteractiveCustomUIPage<ShopsSignPage.Data> implements ShowsTownGold {
    private static final double MAX_REACH_SQUARED = 144.0;
    static final String LANG = TenancyConstants.LANG + "page.";
    private static final int WIDTH = 900;
    private static final int PANEL_HEIGHT = 300;
    private static final List<String> ACTIONS = List.of(
        "OfferPrivate", "OfferRent", "PriceDownBig", "PriceDown", "PriceUp", "PriceUpBig", "Save", "Notice",
        "HoursDay", "HoursAll", "HoursEvening", "Prepay", "GiveBack", "Rent", "Collect");

    private record Context(AetherhavenPlugin plugin, World world, TownManager tm, TenancyService.Site site, UUID uuid,
                           TenancyAccess.Role role) {}

    private final Vector3i sign;
    private String draftOffer;
    private int draftPrice;
    private boolean draftLoaded;
    private boolean confirmGiveBack;
    private String shownOffer = "";
    private Message note = Message.raw("");
    private final boolean diamond;
    private boolean appended;

    private ShopsSignPage(@Nonnull PlayerRef player, @Nonnull Vector3i sign) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Data.CODEC);
        var styles = PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(player);
        this.sign = sign;
    }

    @Nullable
    public static ShopsSignPage create(@Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef, int x, int y, int z) {
        if (!TenancyHooks.enabled()) {
            return null;
        }
        World world = ref.getStore().getExternalData().getWorld();
        BlockType bt = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (bt == null || !TenancyConstants.isSign(bt.getId())) {
            return null;
        }
        ShopsSignPage page = new ShopsSignPage(playerRef, new Vector3i(x, y, z));
        if (page.current(ref, ref.getStore()) == null) {
            playerRef.sendMessage(text("notAShop"));
            return null;
        }
        return page;
    }

    @Nullable
    private Context current(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !TenancyHooks.enabled()) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        BlockType bt = ChunkSectionBlockUtil.blockType(world, sign.x, sign.y, sign.z);
        TransformComponent here = store.getComponent(ref, TransformComponent.getComponentType());
        UUID uuid = playerRef.getUuid();
        if (bt == null || !TenancyConstants.isSign(bt.getId()) || here == null || uuid == null) {
            return null;
        }
        double dx = sign.x + 0.5 - here.getPosition().x;
        double dy = sign.y + 0.5 - here.getPosition().y;
        double dz = sign.z + 0.5 - here.getPosition().z;
        if (dx * dx + dy * dy + dz * dz > MAX_REACH_SQUARED) {
            return null;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownContainingBlock(world.getName(), sign.x, sign.z);
        if (town == null) {
            return null;
        }
        TenancyService.Site site = siteForSign(plugin, world, town);
        if (site == null && PlacedRentSign.bind(plugin, world, tm, town, uuid, sign)) {
            site = TenancyService.siteAt(plugin, town, sign);
        }
        if (site == null) {
            return null;
        }
        TenancyAccess.Role role = TenancyAccess.role(site.lease(), uuid, LotAccessPolicy.mayManage(town, uuid));
        return new Context(plugin, world, tm, site, uuid, role);
    }

    /** The shop whose recorded sign is this block; a sign standing just outside its footprint still counts. */
    @Nullable
    private TenancyService.Site siteForSign(@Nonnull AetherhavenPlugin plugin, @Nonnull World world, @Nonnull TownRecord town) {
        for (PlotInstance plot : town.getPlotInstances()) {
            TenancyService.Site site = plot == null ? null : TenancyService.site(plugin, town, plot);
            if (site != null && sign.equals(TenancySigns.position(world, site))) {
                return site;
            }
        }
        return null;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e,
                      @Nonnull Store<EntityStore> store) {
        fill(ref, b, e, store);
    }

    private boolean fill(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e,
                         @Nonnull Store<EntityStore> store) {
        Context c = current(ref, store);
        if (c == null) {
            close();
            return false;
        }
        if (!appended) {
            b.append(diamond ? "Aetherhaven/ShopsSignPage_Diamond.ui" : "Aetherhaven/ShopsSignPage.ui");
            appended = true;
            for (String action : ACTIONS) {
                e.addEventBinding(CustomUIEventBindingType.Activating, "#" + action, EventData.of("Action", action), false);
            }
            fixedWords(b);
        }
        ShopLease lease = c.site().lease();
        if (!draftLoaded) {
            draftOffer = lease.getOffer();
            draftPrice = lease.getPrice() == 0 ? 25 : lease.getPrice();
            draftLoaded = true;
        }
        TenancySigns.draw(c.world(), c.site());
        long today = TenancyService.today(store);
        boolean open = TenancyService.isOpen(store, lease);
        boolean let = lease.hasTenant();
        boolean commercial = lease.commercial();
        String name = commercial ? TenancyRules.signName(lease) : c.site().def().getDisplayName();
        b.set("#HoursControls.Visible", commercial);
        b.set("#ShopSafeRow.Visible", commercial);
        b.set("#GetDisplays.TextSpans", text(commercial ? "visitor.getDisplays" : "visitor.workstations"));
        b.set("#GetSafe.TextSpans", text(commercial ? "visitor.getSafe" : "visitor.storage"));
        b.set("#GetRent.TextSpans", text(commercial ? "visitor.getRent" : "visitor.prepay"));
        b.set("#ShopName.TextSpans", name != null ? Message.raw(name) : text(ShopLease.OFFER_RENT.equals(lease.getOffer()) ? "name.toLet" : "name.closed"));
        String stateKey = lease.isEnding() ? "state.ending"
            : !let ? (ShopLease.OFFER_RENT.equals(lease.getOffer()) ? "state.toLet" : "state.private")
            : TenancyRules.isBehind(lease) ? "state.behind" : !commercial ? "state.leased" : open ? "state.open" : "state.closed";
        b.set("#ShopState.TextSpans", text(stateKey).param("hours", text("hours." + lease.getHours())));
        boolean priced = let || ShopLease.OFFER_RENT.equals(lease.getOffer());
        b.set("#RentBox.Visible", priced);
        b.set("#RentText.Text", Integer.toString(lease.getPrice()));
        b.set("#RentKind.TextSpans", text("rentKind"));
        Message tenantLine;
        if (let) {
            long days = com.hexvane.aetherhaven.lots.RentMath.daysLeft(lease.getPaidThroughDay(), today);
            tenantLine = text(lease.getNoticeEndsDay() != null ? "tenant.notice" : TenancyRules.isBehind(lease) ? "tenant.behind" : "tenant.paid")
                .param("name", lease.getTenantName() == null ? "?" : lease.getTenantName())
                .param("days", Long.toString(days));
        } else {
            tenantLine = text("tenant.none");
        }
        b.set("#TenantLine.TextSpans", tenantLine);

        boolean landlord = c.role() == TenancyAccess.Role.LANDLORD;
        boolean tenant = c.role() == TenancyAccess.Role.TENANT;
        b.set("#LandlordPanel.Visible", landlord);
        b.set("#TenantPanel.Visible", tenant);
        b.set("#VisitorPanel.Visible", !landlord && !tenant);
        if (landlord) {
            fillLandlord(b, lease, let);
        } else if (tenant) {
            fillTenant(b, lease);
        } else {
            fillVisitor(b, ref, store, c, lease, let);
        }
        List<Custody.Entry> waiting = TenancyClaims.waitingFor(c.uuid());
        b.set("#ReturnsPanel.Visible", !waiting.isEmpty());
        if (!waiting.isEmpty()) {
            Custody.Entry first = waiting.get(0);
            b.set("#ReturnsLine.TextSpans", text("returns.line")
                .param("stacks", Integer.toString(first.stacks().size()))
                .param("gold", Integer.toString(first.gold()))
                .param("more", Integer.toString(waiting.size() - 1)));
        }
        Anchor window = new Anchor();
        window.setWidth(Value.of(WIDTH));
        window.setHeight(Value.of(PANEL_HEIGHT + 300 + (waiting.isEmpty() ? 0 : 66)));
        b.setObject("#ShopsWindow.Anchor", window);
        b.set("#Note.TextSpans", note);
        return true;
    }

    private void fillLandlord(@Nonnull UICommandBuilder b, @Nonnull ShopLease lease, boolean let) {
        boolean editing = !let && !lease.isEnding();
        b.set("#PrivateChosen.Visible", ShopLease.OFFER_PRIVATE.equals(draftOffer));
        b.set("#RentChosen.Visible", ShopLease.OFFER_RENT.equals(draftOffer));
        for (String id : List.of("OfferPrivate", "OfferRent", "PriceDownBig", "PriceDown", "PriceUp", "PriceUpBig", "Save")) {
            b.set("#" + id + ".Disabled", !editing);
        }
        b.set("#PriceValue.Text", Integer.toString(editing ? draftPrice : lease.getPrice()));
        b.set("#OfferHint.TextSpans", text(editing ? (lease.commercial() ? "landlord.hint" : "landlord.plotHint") : "landlord.letHint"));
        b.set("#Notice.Disabled", !let || lease.getNoticeEndsDay() != null || lease.isEnding());
        b.set("#StatsLine.TextSpans", text("landlord.stats")
            .param("sales", Integer.toString(lease.getSales()))
            .param("paid", Integer.toString(lease.getPeriodsPaid()))
            .param("late", Integer.toString(lease.getPeriodsLate())));
    }

    private void fillTenant(@Nonnull UICommandBuilder b, @Nonnull ShopLease lease) {
        b.set("#DayChosen.Visible", ShopLease.HOURS_DAY.equals(lease.getHours()));
        b.set("#AllChosen.Visible", ShopLease.HOURS_ALL.equals(lease.getHours()));
        b.set("#EveningChosen.Visible", ShopLease.HOURS_EVENING.equals(lease.getHours()));
        b.set("#SafeLine.TextSpans", text("tenant.safe").param("gold", Long.toString(lease.getSafeGold())));
        long weeks = lease.getPrice() <= 0 ? 0 : lease.getRentCredit() / lease.getPrice();
        b.set("#CreditLine.TextSpans", text("tenant.credit").param("weeks", Long.toString(weeks)));
        b.set("#Prepay.Disabled", TenancyRules.prepayRoom(lease) <= 0 || lease.isEnding());
        b.set("#GiveBackText.TextSpans", text(confirmGiveBack ? "giveBackSure" : "giveBack"));
    }

    private void fillVisitor(@Nonnull UICommandBuilder b, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                             @Nonnull Context c, @Nonnull ShopLease lease, boolean let) {
        boolean offered = !let && !lease.isEnding() && ShopLease.OFFER_RENT.equals(lease.getOffer());
        shownOffer = TenancyRules.offerKey(lease);
        String town = c.site().town().getDisplayName();
        b.set("#OfferTitle.TextSpans", text(offered ? "visitor.title" : let ? "visitor.taken" : "visitor.notOffered"));
        b.set("#OfferText.TextSpans", text(offered ? "visitor.text" : "visitor.textClosed")
            .param("price", Integer.toString(lease.getPrice())).param("town", town == null ? "" : town));
        b.set("#Rent.Visible", offered);
        long pack = 0;
        var inv = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_FIRST);
        if (inv != null) {
            pack = InventoryMaterials.count(inv, GoldCoinPayment.coinItemId());
        }
        b.set("#Rent.Disabled", pack < lease.getPrice());
        b.set("#RentButtonText.TextSpans", text(pack < lease.getPrice() ? "visitor.cannotAfford" : "visitor.rent")
            .param("price", Integer.toString(lease.getPrice())));
    }

    private static void fixedWords(@Nonnull UICommandBuilder b) {
        b.set("#ShopsTitle.TextSpans", text("title"));
        b.set("#LandlordHead.TextSpans", text("landlord.head"));
        b.set("#OfferPrivateText.TextSpans", text("offer.private"));
        b.set("#OfferRentText.TextSpans", text("offer.rent"));
        b.set("#AskLabel.TextSpans", text("ask"));
        b.set("#PriceStep.TextSpans", text("priceStep"));
        b.set("#SaveText.TextSpans", text("save"));
        b.set("#NoticeText.TextSpans", text("notice"));
        b.set("#HoursHead.TextSpans", text("tenant.head"));
        b.set("#HoursDayText.TextSpans", text("hours.day"));
        b.set("#HoursAllText.TextSpans", text("hours.all"));
        b.set("#HoursEveningText.TextSpans", text("hours.evening"));
        b.set("#PrepayText.TextSpans", text("prepay"));
        b.set("#GiveBackHint.TextSpans", text("giveBackHint"));
        b.set("#GetDisplays.TextSpans", text("visitor.getDisplays"));
        b.set("#GetSafe.TextSpans", text("visitor.getSafe"));
        b.set("#GetRent.TextSpans", text("visitor.getRent"));
        b.set("#CollectText.TextSpans", text("returns.take"));
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        Context c = current(ref, store);
        if (c == null || data.action == null) {
            close();
            return;
        }
        note = Message.raw("");
        ShopLease lease = c.site().lease();
        boolean landlord = c.role() == TenancyAccess.Role.LANDLORD;
        boolean tenant = c.role() == TenancyAccess.Role.TENANT;
        boolean editing = landlord && !lease.hasTenant() && !lease.isEnding();
        if (!"GiveBack".equals(data.action)) {
            confirmGiveBack = false;
        }
        switch (data.action) {
            case "OfferPrivate" -> { if (editing) { draftOffer = ShopLease.OFFER_PRIVATE; note = text("note.unsaved"); } }
            case "OfferRent" -> { if (editing) { draftOffer = ShopLease.OFFER_RENT; note = text("note.unsaved"); } }
            case "PriceDownBig" -> step(editing, -50);
            case "PriceDown" -> step(editing, -TenancyRules.PRICE_STEP);
            case "PriceUp" -> step(editing, TenancyRules.PRICE_STEP);
            case "PriceUpBig" -> step(editing, 50);
            case "Save" -> {
                if (editing) {
                    lease.setOffer(draftOffer);
                    lease.setPrice(draftPrice);
                    c.tm().updateTown(c.site().town());
                    note = text(ShopLease.OFFER_RENT.equals(draftOffer) ? "note.savedRent" : "note.savedPrivate");
                }
            }
            case "Notice" -> {
                if (landlord && TenancyRules.giveNotice(lease)) {
                    c.tm().updateTown(c.site().town());
                    note = text("note.notice");
                }
            }
            case "HoursDay" -> hours(c, tenant && lease.commercial(), ShopLease.HOURS_DAY);
            case "HoursAll" -> hours(c, tenant && lease.commercial(), ShopLease.HOURS_ALL);
            case "HoursEvening" -> hours(c, tenant && lease.commercial(), ShopLease.HOURS_EVENING);
            case "Prepay" -> prepay(c, ref, store, tenant);
            case "GiveBack" -> giveBack(c, ref, store, tenant);
            case "Rent" -> rent(c, ref, store);
            case "Collect" -> collect(c, ref, store);
            default -> { }
        }
        refresh(ref, store);
    }

    private void refresh(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        UICommandBuilder b = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        if (fill(ref, b, e, store)) {
            sendUpdate(b, e, false);
        }
    }

    private void step(boolean editing, int delta) {
        if (!editing) {
            return;
        }
        int p = draftPrice + delta;
        draftPrice = Math.max(TenancyRules.MIN_PRICE, Math.min(TenancyRules.MAX_PRICE, p - Math.floorMod(p, TenancyRules.PRICE_STEP)));
        note = text("note.unsaved");
    }

    private void hours(@Nonnull Context c, boolean tenant, @Nonnull String hours) {
        if (!tenant || c.site().lease().isEnding()) {
            return;
        }
        c.site().lease().setHours(hours);
        c.tm().updateTown(c.site().town());
        TenancySigns.draw(c.world(), c.site());
        note = text("note.hours");
    }

    private void prepay(@Nonnull Context c, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, boolean tenant) {
        ShopLease lease = c.site().lease();
        if (!tenant || TenancyRules.prepayRoom(lease) <= 0 || lease.isEnding()) {
            return;
        }
        if (!TenancyHooks.payFromPack(store, ref, lease.getPrice())) {
            note = text("note.cannotAfford");
            return;
        }
        TenancyRules.prepay(lease);
        c.tm().updateTown(c.site().town());
        UiSoundEffects.play2dUi(ref, store, TenancyConstants.SOUND_RENT_COINS);
        note = text("note.prepaid");
    }

    private void giveBack(@Nonnull Context c, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, boolean tenant) {
        if (!tenant || c.site().lease().isEnding()) {
            return;
        }
        if (!confirmGiveBack) {
            confirmGiveBack = true;
            note = text("note.giveBackConfirm");
            return;
        }
        confirmGiveBack = false;
        TenancyService.endLease(c.plugin(), c.world(), c.site().town(), c.site().plot(), TenancyRules.EndReason.GIVEN_BACK,
            entry -> {
                note = text(entry == null ? "note.giveBackFailed" : "note.givenBack");
                if (ref.isValid()) {
                    refresh(ref, ref.getStore());
                }
            });
        note = text("note.ending");
    }

    private void rent(@Nonnull Context c, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        ShopLease lease = c.site().lease();
        TownRecord town = c.site().town();
        int here = town.getShops().countFor(c.uuid());
        TenancyRules.Problem problem = TenancyRules.canTake(lease, c.uuid(), town.isOwner(c.uuid()), here, shownOffer);
        if (problem != TenancyRules.Problem.NONE) {
            note = text("problem." + problem.name().toLowerCase(java.util.Locale.ROOT));
            return;
        }
        if (!TenancyHooks.payFromPack(store, ref, lease.getPrice())) {
            note = text("note.cannotAfford");
            return;
        }
        TenancyRules.take(lease, c.uuid(), playerRef.getUsername(), TenancyService.today(store));
        c.tm().updateTown(town);
        TenancySigns.draw(c.world(), c.site());
        UiSoundEffects.play2dUi(ref, store, TenancyConstants.SOUND_RENT_COINS);
        note = text("note.rented");
    }

    private void collect(@Nonnull Context c, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        TenancyClaims.Result r = TenancyClaims.claimOne(c.world(), store, ref, c.uuid(), ok -> {
            note = text(ok ? "note.collected" : "note.collectFailed");
            if (ok && ref.isValid()) UiSoundEffects.play2dUi(ref, ref.getStore(), TenancyConstants.SOUND_PARCEL);
            if (ref.isValid()) {
                refresh(ref, ref.getStore());
            }
        });
        note = text("returns." + r.name().toLowerCase(java.util.Locale.ROOT));
    }

    @Nonnull
    static Message text(@Nonnull String key) {
        return Message.translation(LANG + key);
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .build();
        String action;
    }
}
