package com.hexvane.aetherhaven.noticeboard;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.calendar.VillagerBirthdayIndex;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.festival.FestivalDefinition;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownLogEntry;
import com.hexvane.aetherhaven.town.TownLogMessage;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.NpcPortraitProvider;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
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

/** The town's daily bulletin: today, the town at a glance, and the latest news. */
public final class NoticeBoardPage extends AetherhavenInteractiveCustomUIPage<NoticeBoardPage.Data> {
    public static final String PAGE_ID = "AetherhavenNoticeBoard";
    static final String LAYOUT = "Aetherhaven/NoticeBoardPage.ui";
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
    private final boolean diamond;


    public NoticeBoardPage(@Nonnull PlayerRef player, @Nonnull UUID townId) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Data.CODEC);
        this.townId = townId;
        var styles = PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(player);
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store
    ) {
        fill(b, store);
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

    private void fill(@Nonnull UICommandBuilder b, @Nonnull Store<EntityStore> store) {
        b.append(diamond ? "Aetherhaven/NoticeBoardPage_Diamond.ui" : LAYOUT);
        b.set("#NoticeTitle.TextSpans", text("title"));
        b.set("#FestivalHead.TextSpans", text("festivalHead"));
        b.set("#BirthdayHead.TextSpans", text("birthdayHead"));
        b.set("#TownHead.TextSpans", text("townHead"));
        b.set("#NewsHead.TextSpans", text("newsHead"));
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        TownRecord town = plugin == null ? null : AetherhavenWorldRegistries
            .getOrCreateTownManager(store.getExternalData().getWorld(), plugin).getTown(townId);
        if (town == null) {
            b.set("#TownName.TextSpans", text("townGone"));
            return;
        }
        b.set("#TownName.TextSpans", Message.raw(town.getDisplayName() == null ? "" : town.getDisplayName()));
        fillToday(b, plugin, town, store);
        fillTown(b, plugin, town);
        fillNews(b, town);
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
        for (var r : town.getResidentNpcRecords()) {
            if (r != null && r.getTownsfolkIdentity() == null && !r.isPendingDawnRevival() && r.getNpcRoleId() != null) {
                living.add(r.getNpcRoleId());
            }
        }
        VillagerBirthdayIndex index = VillagerBirthdayIndex.fromCatalog(plugin.getVillagerDefinitionCatalog());
        int rows = 0;
        for (int d = 0; d <= BIRTHDAY_DAYS && rows < BIRTHDAY_ROWS; d++) {
            var on = AetherhavenCalendar.from(now.plusDays(d));
            for (VillagerDefinition def : index.birthdaysOn(on)) {
                if (rows >= BIRTHDAY_ROWS || !living.contains(def.getNpcRoleId())) {
                    continue;
                }
                b.append("#Birthdays", diamond ? "Aetherhaven/NoticeBoardBirthdayRow_Diamond.ui" : BIRTHDAY_ROW);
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
            b.append("#Birthdays", diamond ? "Aetherhaven/NoticeBoardBirthdayRow_Diamond.ui" : BIRTHDAY_ROW);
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

    private void fillNews(@Nonnull UICommandBuilder b, @Nonnull TownRecord town) {
        List<TownLogEntry> log = town.getTownLog();
        List<TownLogEntry> latest = new ArrayList<>();
        for (int i = log.size() - 1; i >= 0 && latest.size() < NEWS_LINES; i--) {
            latest.add(log.get(i));
        }
        if (latest.isEmpty()) {
            b.append("#News", diamond ? "Aetherhaven/NoticeBoardNewsRow_Diamond.ui" : NEWS_ROW);
            b.set("#News[0] #Pin.ItemId", ICON_NEWS);
            b.set("#News[0] #When.Text", "");
            b.set("#News[0] #Line.TextSpans", text("newsNone"));
            return;
        }
        for (int i = 0; i < latest.size(); i++) {
            TownLogEntry entry = latest.get(i);
            b.append("#News", diamond ? "Aetherhaven/NoticeBoardNewsRow_Diamond.ui" : NEWS_ROW);
            String row = "#News[" + i + "]";
            b.set(row + " #Pin.ItemId", ICON_NEWS);
            b.set(row + " #When.Text", AetherhavenCalendar.formatDateFromEpochDay(entry.getGameEpochDay()));
            b.set(row + " #Line.TextSpans", TownLogMessage.render(entry));
        }
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new).build();
    }
}
