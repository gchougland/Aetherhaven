package com.hexvane.aetherhaven.noticeboard;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.calendar.VillagerBirthdayIndex;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.festival.FestivalDefinition;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogMessage;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.NpcPortraitProvider;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.LocalDateTime;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The town's daily bulletin: today, the town at a glance, the latest news and three neighbourly requests. */
public final class NoticeBoardPage extends AetherhavenInteractiveCustomUIPage<NoticeBoardPage.Data> {
    public static final String PAGE_ID = "AetherhavenNoticeBoard";
    static final String LAYOUT = "Aetherhaven/NoticeBoardPage.ui";
    static final String REQUEST_CARD = "Aetherhaven/NoticeBoardRequestCard.ui";
    static final String BIRTHDAY_ROW = "Aetherhaven/NoticeBoardBirthdayRow.ui";
    static final String NEWS_ROW = "Aetherhaven/NoticeBoardNewsRow.ui";
    static final String ICON_TODAY = "Aetherhaven_Calendar";
    static final String ICON_FESTIVAL = "Plant_Flower_Common_Yellow";
    static final String ICON_LEVEL = "Aetherhaven_Charter";
    static final String ICON_RESIDENTS = "Furniture_Village_Door";
    static final String ICON_FOOD = "Food_Bread";
    static final String ICON_NEWS = "Deco_Scroll";
    static final int NEWS_LINES = 5;
    static final int BIRTHDAY_DAYS = 7;
    static final int BIRTHDAY_ROWS = 3;
    /** Every line on this page comes from this bundle. */
    static final String LANG = "aetherhaven_noticeboard.page.";

    private final UUID townId;
    private boolean appended;
    @Nullable
    private Message note;

    public NoticeBoardPage(@Nonnull PlayerRef player, @Nonnull UUID townId) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Data.CODEC);
        this.townId = townId;
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store
    ) {
        // A full build starts from an empty page, so the layout must be appended again.
        appended = false;
        fill(ref, b, e, store);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if ("Give".equals(data.action) && data.key != null) {
            note = give(ref, store, data.key);
        }
        UICommandBuilder b = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        fill(ref, b, e, store);
        sendUpdate(b, e, false);
    }

    @Nullable
    private TownRecord town(@Nonnull Store<EntityStore> store, @Nonnull TownManager[] managerOut) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        managerOut[0] = tm;
        return tm.getTown(townId);
    }

    @Nonnull
    private Message give(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull String key) {
        int index;
        Long shownDay;
        try {
            int sep = key.indexOf(':');
            if (sep < 0) {
                return null;
            }
            index = Integer.parseInt(key.substring(0, sep));
            shownDay = Long.parseLong(key.substring(sep + 1));
        } catch (NumberFormatException ex) {
            return null;
        }
        TownManager[] tm = new TownManager[1];
        TownRecord town = town(store, tm);
        UUID playerUuid = playerRef.getUuid();
        if (town == null || playerUuid == null || !town.hasMemberOrOwner(playerUuid)) {
            return text("refuse.notMember");
        }
        World world = store.getExternalData().getWorld();
        var result = NoticeBoardService.handOver(world, store, ref, playerUuid,
            playerRef.getUsername() != null ? playerRef.getUsername() : "A neighbour", tm[0], town, index, shownDay);
        return switch (result.refusal()) {
            case OK -> thanks(result);
            case STALE -> text("refuse.stale");
            case ALREADY_DONE -> text("refuse.done");
            case NOT_ENOUGH -> text("refuse.notEnough");
            case UNKNOWN -> null;
        };
    }

    @Nonnull
    private static Message thanks(@Nonnull NoticeBoardService.HandOver result) {
        List<Message> parts = new ArrayList<>();
        for (String line : NoticeBoardRules.thanksLines(result.bonus(), result.reputation(), result.goldToTreasury())) {
            if (!parts.isEmpty()) {
                parts.add(Message.raw(" "));
            }
            parts.add(Message.translation(LANG + line)
                .param("gold", Integer.toString(result.gold())).param("bonus", Integer.toString(result.bonus())));
        }
        return Message.join(parts.toArray(Message[]::new));
    }

    @Nonnull
    static Message text(@Nonnull String key) {
        return Message.translation(LANG + key);
    }

    @Nonnull
    static String nameOf(@Nullable VillagerDefinition def, @Nonnull String fallback) {
        String n = def == null ? null : def.getDisplayName();
        return n == null || n.isBlank() ? fallback : n;
    }

    private void fill(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store
    ) {
        if (!appended) {
            b.append(LAYOUT);
            appended = true;
            b.set("#NoticeTitle.TextSpans", text("title"));
            b.set("#FestivalHead.TextSpans", text("festivalHead"));
            b.set("#BirthdayHead.TextSpans", text("birthdayHead"));
            b.set("#TownHead.TextSpans", text("townHead"));
            b.set("#NewsHead.TextSpans", text("newsHead"));
            b.set("#RequestsHead.TextSpans", text("requestsHead"));
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager[] tm = new TownManager[1];
        TownRecord town = town(store, tm);
        b.clear("#Birthdays");
        b.clear("#News");
        b.clear("#Requests");
        if (plugin == null || town == null) {
            b.set("#TownName.TextSpans", text("townGone"));
            return;
        }
        long today = VillagerReputationService.currentGameEpochDay(store);
        if (NoticeBoardService.ensureToday(plugin, town, today)) {
            tm[0].updateTown(town);
        }
        b.set("#TownName.TextSpans", Message.raw(town.getDisplayName() == null ? "" : town.getDisplayName()));
        fillToday(b, plugin, town, store);
        fillTown(b, plugin, town);
        fillNews(b, town);
        fillRequests(ref, b, e, store, town);
        b.set("#Note.TextSpans", note == null ? Message.raw("") : note);
    }

    private void fillToday(
        @Nonnull UICommandBuilder b, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull Store<EntityStore> store
    ) {
        b.set("#TodayIcon.ItemId", ICON_TODAY);
        b.set("#FestivalIcon.ItemId", ICON_FESTIVAL);
        WorldTimeResource wtr = store.getResource(WorldTimeResource.getResourceType());
        if (wtr == null) {
            b.set("#TodayDate.TextSpans", Message.raw(""));
            b.set("#TodayWeekday.TextSpans", Message.raw(""));
            b.set("#FestivalText.TextSpans", Message.raw(""));
            return;
        }
        LocalDateTime now = wtr.getGameDateTime();
        AetherhavenCalendar.CalendarDate date = AetherhavenCalendar.from(now);
        b.set("#TodayDate.TextSpans", Message.raw(date.displayText()));
        b.set("#TodayWeekday.TextSpans", text("weekday." + now.getDayOfWeek().name().toLowerCase(Locale.ROOT)));
        var festivals = plugin.getFestivalCatalog();
        FestivalDefinition[] found = new FestivalDefinition[1];
        int days = NoticeBoardRules.daysUntil(AetherhavenCalendar.DAYS_PER_YEAR, d -> {
            var on = AetherhavenCalendar.from(now.plusDays(d));
            found[0] = festivals.festivalOn(on.season(), on.dayOfSeason());
            return found[0] != null;
        });
        if (days < 0 || found[0] == null) {
            b.set("#FestivalText.TextSpans", text("festivalNone"));
        } else {
            String name = found[0].getDisplayName();
            b.set("#FestivalText.TextSpans", text(days == 0 ? "festivalToday" : days == 1 ? "festivalTomorrow" : "festivalInDays")
                .param("name", name == null ? "" : name).param("days", Integer.toString(days)));
        }
        Set<String> living = new HashSet<>();
        for (var r : NoticeBoardService.coreResidents(plugin, town)) {
            living.add(r.roleId());
        }
        VillagerBirthdayIndex index = VillagerBirthdayIndex.fromCatalog(plugin.getVillagerDefinitionCatalog());
        int rows = 0;
        for (int d = 0; d <= BIRTHDAY_DAYS && rows < BIRTHDAY_ROWS; d++) {
            var on = AetherhavenCalendar.from(now.plusDays(d));
            for (VillagerDefinition def : index.birthdaysOn(on)) {
                if (rows >= BIRTHDAY_ROWS || !living.contains(def.getNpcRoleId())) {
                    continue;
                }
                b.append("#Birthdays", BIRTHDAY_ROW);
                String row = "#Birthdays[" + rows + "]";
                b.set(row + " #BdayFace.AssetPath", NpcPortraitProvider.portraitPathForRoleId(def.getNpcRoleId()));
                // Loves are earned: only what someone in this town has found out by giving is shown.
                List<String> known = NoticeBoardRules.discoveredLoves(
                    town.getVillagerGiftLogByRoleId().get(def.getNpcRoleId()), def.getGiftLoves());
                String gift = known.isEmpty() ? null : known.get(0);
                String when = d == 0 ? "bdayToday" : d == 1 ? "bdayTomorrow" : "bdayInDays";
                b.set(row + " #Who.TextSpans", def.getDisplayName() == null || def.getDisplayName().isBlank()
                    ? text("neighbour") : Message.raw(def.getDisplayName()));
                if (gift != null) {
                    b.set(row + " #Gift.ItemId", gift);
                    b.set(row + " #Love.TextSpans", text(when + "Loves").param("days", Integer.toString(d))
                        .param("item", UiMaterialLabels.itemLabelForPlayer(playerRef, gift)));
                } else {
                    b.set(row + " #Gift.Visible", false);
                    b.set(row + " #GiftUnknown.Visible", true);
                    b.set(row + " #Love.TextSpans", text(when + "Unknown").param("days", Integer.toString(d)));
                }
                rows++;
            }
        }
        if (rows == 0) {
            b.append("#Birthdays", BIRTHDAY_ROW);
            b.set("#Birthdays[0] #BdayFace.Visible", false);
            b.set("#Birthdays[0] #Gift.ItemId", ICON_TODAY);
            b.set("#Birthdays[0] #Who.TextSpans", text("bdayNone"));
            b.set("#Birthdays[0] #Love.TextSpans", Message.raw(""));
        }
    }

    private static void fillTown(@Nonnull UICommandBuilder b, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town) {
        var snap = TownPopulation.snapshot(town, plugin.getConstructionCatalog());
        b.set("#LevelIcon.ItemId", ICON_LEVEL);
        b.set("#ResidentsIcon.ItemId", ICON_RESIDENTS);
        b.set("#FoodIcon.ItemId", ICON_FOOD);
        b.set("#TreasuryIcon.ItemId", GoldCoinPayment.coinItemId());
        b.set("#LevelText.TextSpans", text(snap.nextLevelPopulation() > 0 ? "level" : "levelTop")
            .param("level", Integer.toString(snap.level())).param("next", Integer.toString(snap.nextLevelPopulation())));
        b.set("#LevelBar.Value", snap.levelProgress());
        b.set("#ResidentsText.TextSpans", text(snap.residents() == 1 ? "residentsOne" : "residents")
            .param("count", Integer.toString(snap.residents())));
        b.set("#FoodText.TextSpans", text("food")
            .param("food", Integer.toString(snap.foodPoints())).param("capacity", Integer.toString(snap.capacity())));
        b.set("#TreasuryText.TextSpans", text("treasury").param("gold", Long.toString(town.getTreasuryGoldCoinCount())));
    }

    private static void fillNews(@Nonnull UICommandBuilder b, @Nonnull TownRecord town) {
        List<TownLogEntry> log = town.getTownLog();
        List<TownLogEntry> latest = new ArrayList<>();
        for (int i = log.size() - 1; i >= 0 && latest.size() < NEWS_LINES; i--) {
            latest.add(log.get(i));
        }
        if (latest.isEmpty()) {
            b.append("#News", NEWS_ROW);
            b.set("#News[0] #Pin.ItemId", ICON_NEWS);
            b.set("#News[0] #When.Text", "");
            b.set("#News[0] #Line.TextSpans", text("newsNone"));
            return;
        }
        for (int i = 0; i < latest.size(); i++) {
            TownLogEntry entry = latest.get(i);
            b.append("#News", NEWS_ROW);
            String row = "#News[" + i + "]";
            b.set(row + " #Pin.ItemId", ICON_NEWS);
            b.set(row + " #When.Text", AetherhavenCalendar.formatDateFromEpochDay(entry.getGameEpochDay()));
            b.set(row + " #Line.TextSpans", TownLogMessage.render(entry));
        }
    }

    private void fillRequests(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e,
        @Nonnull Store<EntityStore> store, @Nonnull TownRecord town
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownNoticeBoard board = town.getNoticeBoard();
        List<TownNoticeBoard.Request> requests = board.getRequests();
        var pack = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        int done = 0;
        for (int i = 0; i < requests.size(); i++) {
            TownNoticeBoard.Request r = requests.get(i);
            if (r.isDone()) {
                done++;
            }
            b.append("#Requests", REQUEST_CARD);
            String card = "#Requests[" + i + "]";
            VillagerDefinition def = plugin == null ? null : plugin.getVillagerDefinitionCatalog().byNpcRoleId(r.getVillagerRoleId());
            // Each note on the board is a different paper with a different pin, so the cards do not look stamped out.
            String[] variants = {"A", "B", "C"};
            for (int v = 0; v < variants.length; v++) {
                b.set(card + " #Paper" + variants[v] + ".Visible", v == i % variants.length);
                b.set(card + " #Pin" + variants[v] + ".Visible", v == i % variants.length);
            }
            b.set(card + " #ReqFace.AssetPath", NpcPortraitProvider.portraitPathForRoleId(r.getVillagerRoleId()));
            b.set(card + " #Villager.Text", nameOf(def, r.getKind()));
            b.set(card + " #Ask.TextSpans", text(r.isDone() ? "askDone" : "ask"));
            b.set(card + " #Item.ItemId", r.getItemId());
            b.set(card + " #ItemName.TextSpans", text("itemCount").param("count", Integer.toString(r.getCount()))
                .param("item", UiMaterialLabels.itemLabelForPlayer(playerRef, r.getItemId())));
            int carried = InventoryMaterials.count(pack, r.getItemId());
            b.set(card + " #Carry.TextSpans", r.isDone() ? Message.raw("") : text("carry").param("count", Integer.toString(carried)));
            b.set(card + " #Coin.ItemId", GoldCoinPayment.coinItemId());
            b.set(card + " #Reward.TextSpans", text("reward").param("gold", Integer.toString(r.getGold())));
            b.set(card + " #GiveText.TextSpans", text(r.isDone() ? "giveDone" : "give"));
            b.set(card + " #Give.Disabled", r.isDone() || carried < r.getCount());
            e.addEventBinding(CustomUIEventBindingType.Activating, card + " #Give",
                EventData.of("Action", "Give").append("Key", i + ":" + board.getDay()), false);
        }
        if (requests.isEmpty()) {
            b.append("#Requests", REQUEST_CARD);
            b.set("#Requests[0] #Villager.TextSpans", text("emptyTitle"));
            b.set("#Requests[0] #Ask.TextSpans", text("emptyAsk"));
            b.set("#Requests[0] #ReqFace.Visible", false);
            b.set("#Requests[0] #Item.ItemId", ICON_NEWS);
            b.set("#Requests[0] #ItemName.TextSpans", text("emptyItem"));
            b.set("#Requests[0] #Carry.TextSpans", Message.raw(""));
            b.set("#Requests[0] #Coin.ItemId", GoldCoinPayment.coinItemId());
            b.set("#Requests[0] #Reward.TextSpans", text("emptyReward"));
            b.set("#Requests[0] #Give.Visible", false);
            b.set("#BonusText.TextSpans", text("bonusNoVillagers"));
        } else if (board.isBonusPaid()) {
            b.set("#BonusText.TextSpans", text("bonusPaid"));
        } else if (requests.size() < NoticeBoardRules.REQUESTS_PER_DAY) {
            b.set("#BonusText.TextSpans", text("bonusFew")
                .param("done", Integer.toString(done)).param("count", Integer.toString(requests.size())));
        } else {
            b.set("#BonusText.TextSpans", text("bonusAll").param("done", Integer.toString(done))
                .param("count", Integer.toString(requests.size())).param("gold", Integer.toString(NoticeBoardRules.ALL_DONE_BONUS_GOLD)));
        }
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key).add()
            .build();
        String action;
        String key;
    }
}
