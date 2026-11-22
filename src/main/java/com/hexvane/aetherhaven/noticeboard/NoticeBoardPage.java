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
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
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

    private final UUID townId;
    private boolean appended;
    @Nullable
    private String note;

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
    private String give(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull String key) {
        int index;
        Long shownDay;
        try {
            int sep = key.indexOf(':');
            if (sep < 0) {
                return "";
            }
            index = Integer.parseInt(key.substring(0, sep));
            shownDay = Long.parseLong(key.substring(sep + 1));
        } catch (NumberFormatException ex) {
            return "";
        }
        TownManager[] tm = new TownManager[1];
        TownRecord town = town(store, tm);
        UUID playerUuid = playerRef.getUuid();
        if (town == null || playerUuid == null || !town.hasMemberOrOwner(playerUuid)) {
            return "Only members of this town can answer its requests.";
        }
        World world = store.getExternalData().getWorld();
        var result = NoticeBoardService.handOver(world, store, ref, playerUuid,
            playerRef.getUsername() != null ? playerRef.getUsername() : "A neighbour", tm[0], town, index, shownDay);
        return switch (result.refusal()) {
            case OK -> thanks(result);
            case STALE -> "A new day has begun. Take a look at today's requests.";
            case ALREADY_DONE -> "Someone has already helped with that one today.";
            case NOT_ENOUGH -> "You are not carrying enough of that yet.";
            case UNKNOWN -> "";
        };
    }

    @Nonnull
    private static String thanks(@Nonnull NoticeBoardService.HandOver result) {
        return NoticeBoardRules.thanks(result.gold(), result.bonus(), result.reputation(), result.goldToTreasury());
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
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownManager[] tm = new TownManager[1];
        TownRecord town = town(store, tm);
        b.clear("#Birthdays");
        b.clear("#News");
        b.clear("#Requests");
        if (plugin == null || town == null) {
            b.set("#TownName.Text", "This town is gone.");
            return;
        }
        long today = VillagerReputationService.currentGameEpochDay(store);
        if (NoticeBoardService.ensureToday(plugin, town, today)) {
            tm[0].updateTown(town);
        }
        b.set("#TownName.Text", town.getDisplayName());
        fillToday(b, plugin, town, store);
        fillTown(b, plugin, town);
        fillNews(b, town);
        fillRequests(ref, b, e, store, town);
        b.set("#Note.Text", note == null ? "" : note);
    }

    private void fillToday(
        @Nonnull UICommandBuilder b, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull Store<EntityStore> store
    ) {
        b.set("#TodayIcon.ItemId", ICON_TODAY);
        b.set("#FestivalIcon.ItemId", ICON_FESTIVAL);
        WorldTimeResource wtr = store.getResource(WorldTimeResource.getResourceType());
        if (wtr == null) {
            b.set("#TodayDate.Text", "");
            b.set("#TodayWeekday.Text", "");
            b.set("#FestivalText.Text", "");
            return;
        }
        LocalDateTime now = wtr.getGameDateTime();
        AetherhavenCalendar.CalendarDate date = AetherhavenCalendar.from(now);
        b.set("#TodayDate.Text", date.displayText());
        b.set("#TodayWeekday.Text", now.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        var festivals = plugin.getFestivalCatalog();
        FestivalDefinition[] found = new FestivalDefinition[1];
        int days = NoticeBoardRules.daysUntil(AetherhavenCalendar.DAYS_PER_YEAR, d -> {
            var on = AetherhavenCalendar.from(now.plusDays(d));
            found[0] = festivals.festivalOn(on.season(), on.dayOfSeason());
            return found[0] != null;
        });
        if (days < 0 || found[0] == null) {
            b.set("#FestivalText.Text", "No festival on the calendar.");
        } else {
            String name = found[0].getDisplayName();
            b.set("#FestivalText.Text", days == 0 ? name + " is today!"
                : days == 1 ? name + " is tomorrow." : name + " is in " + days + " days.");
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
                String when = d == 0 ? "Today" : d == 1 ? "Tomorrow" : "In " + d + " days";
                b.set(row + " #Who.Text", nameOf(def, "A neighbour"));
                if (gift != null) {
                    b.set(row + " #Gift.ItemId", gift);
                    b.set(row + " #Love.Text", when + ". Loves " + UiMaterialLabels.itemLabelForPlayer(playerRef, gift));
                } else {
                    b.set(row + " #Gift.Visible", false);
                    b.set(row + " #GiftUnknown.Visible", true);
                    b.set(row + " #Love.Text", when + ". Give gifts to learn what they love.");
                }
                rows++;
            }
        }
        if (rows == 0) {
            b.append("#Birthdays", BIRTHDAY_ROW);
            b.set("#Birthdays[0] #BdayFace.Visible", false);
            b.set("#Birthdays[0] #Gift.ItemId", ICON_TODAY);
            b.set("#Birthdays[0] #Who.Text", "No birthdays this week.");
            b.set("#Birthdays[0] #Love.Text", "");
        }
    }

    private static void fillTown(@Nonnull UICommandBuilder b, @Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town) {
        var snap = TownPopulation.snapshot(town, plugin.getConstructionCatalog());
        b.set("#LevelIcon.ItemId", ICON_LEVEL);
        b.set("#ResidentsIcon.ItemId", ICON_RESIDENTS);
        b.set("#FoodIcon.ItemId", ICON_FOOD);
        b.set("#TreasuryIcon.ItemId", GoldCoinPayment.coinItemId());
        b.set("#LevelText.Text", snap.nextLevelPopulation() > 0
            ? "Level " + snap.level() + ". Next at " + snap.nextLevelPopulation() + " residents."
            : "Level " + snap.level() + ". The highest level!");
        b.set("#LevelBar.Value", snap.levelProgress());
        b.set("#ResidentsText.Text", snap.residents() == 1 ? "1 resident" : snap.residents() + " residents");
        b.set("#FoodText.Text", "Food " + snap.foodPoints() + ", enough for " + snap.capacity() + " residents");
        b.set("#TreasuryText.Text", town.getTreasuryGoldCoinCount() + " gold in the treasury");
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
            b.set("#News[0] #Line.Text", "Nothing has happened yet. Quiet days are nice too.");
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
            b.set(card + " #Ask.Text", r.isDone() ? "All sorted, thank you!" : "Could anyone spare a few of these?");
            b.set(card + " #Item.ItemId", r.getItemId());
            b.set(card + " #ItemName.Text", r.getCount() + " x " + UiMaterialLabels.itemLabelForPlayer(playerRef, r.getItemId()));
            int carried = InventoryMaterials.count(pack, r.getItemId());
            b.set(card + " #Carry.Text", r.isDone() ? "" : "You carry " + carried);
            b.set(card + " #Coin.ItemId", GoldCoinPayment.coinItemId());
            b.set(card + " #Reward.Text", r.getGold() + " gold and a little friendship");
            b.set(card + " #GiveText.Text", r.isDone() ? "Done" : "Hand over");
            b.set(card + " #Give.Disabled", r.isDone() || carried < r.getCount());
            e.addEventBinding(CustomUIEventBindingType.Activating, card + " #Give",
                EventData.of("Action", "Give").append("Key", i + ":" + board.getDay()), false);
        }
        if (requests.isEmpty()) {
            b.append("#Requests", REQUEST_CARD);
            b.set("#Requests[0] #Villager.Text", "Nothing pinned yet");
            b.set("#Requests[0] #Ask.Text", "Villagers who move in will pin requests here each morning.");
            b.set("#Requests[0] #ReqFace.Visible", false);
            b.set("#Requests[0] #Item.ItemId", ICON_NEWS);
            b.set("#Requests[0] #ItemName.Text", "Check back tomorrow");
            b.set("#Requests[0] #Carry.Text", "");
            b.set("#Requests[0] #Coin.ItemId", GoldCoinPayment.coinItemId());
            b.set("#Requests[0] #Reward.Text", "Requests pay gold and friendship");
            b.set("#Requests[0] #Give.Visible", false);
            b.set("#BonusText.Text", "No core villagers live here yet, so nobody is asking for help.");
        } else if (board.isBonusPaid()) {
            b.set("#BonusText.Text", "Every request is done today. The town thanks you!");
        } else if (requests.size() < NoticeBoardRules.REQUESTS_PER_DAY) {
            b.set("#BonusText.Text", done + " of " + requests.size() + " done. New requests come each morning.");
        } else {
            b.set("#BonusText.Text", done + " of " + requests.size() + " done. Finish all three for "
                + NoticeBoardRules.ALL_DONE_BONUS_GOLD + " bonus gold.");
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
