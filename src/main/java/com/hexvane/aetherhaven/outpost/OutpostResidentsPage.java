package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkSkill;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.PlayerUiStyle;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The resident page of a repaired outpost (design 12): who lives in the fort's beds, with portrait, posting and skill
 * in the chosen specialty, and a tick box to give or take a bed; the specialty, picked from the plan's list; and the
 * stockpile, each good with its picture, how full it is and when it goes home. Opened from the standard's Residents,
 * Specialty and Stockpile rows, and by using an empty stockpile.
 */
public final class OutpostResidentsPage extends AetherhavenInteractiveCustomUIPage<OutpostResidentsPage.PageData> {
    private static final String PEOPLE = "#PeopleScroll #PeopleRows";
    private static final String STOCK = "#StockScroll #StockRows";
    private static final String SPECIALTIES = "#SpecialtyRows";

    @Nonnull
    private final UUID townId;
    @Nonnull
    private final String outpostId;
    private final boolean diamond;
    private boolean templateAppended;
    @Nullable
    private Message notice;

    public OutpostResidentsPage(@Nonnull PlayerRef playerRef, @Nonnull UUID townId, @Nonnull String outpostId) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, PageData.CODEC);
        var styles = PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(playerRef);
        this.townId = townId;
        this.outpostId = outpostId;
    }

    /** Opens the page for a player. World thread. */
    public static void open(
        @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull UUID townId, @Nonnull String outpostId,
        @Nullable Message notice
    ) {
        Player player = store.getComponent(ref, Player.getComponentType());
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (player == null || playerRef == null) {
            return;
        }
        OutpostResidentsPage page = new OutpostResidentsPage(playerRef, townId, outpostId);
        page.notice = notice;
        player.getPageManager().openCustomPage(ref, store, page);
    }

    @Nonnull
    private static Message text(@Nonnull String key) {
        return OutpostClaimService.text("residentspage." + key);
    }

    @Nonnull
    private static Message itemName(@Nonnull String itemId) {
        Item item = Item.getAssetMap().getAsset(itemId);
        String key = item == null ? null : item.getTranslationKey();
        return key == null || key.isBlank() ? Message.raw(itemId.replace('_', ' ')) : Message.translation(key);
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder c, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store
    ) {
        if (!templateAppended) {
            c.append(diamond ? "Aetherhaven/OutpostResidentsPage_Diamond.ui" : "Aetherhaven/OutpostResidentsPage.ui");
            templateAppended = true;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = store.getExternalData().getWorld();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        OutpostRecord outpost = OutpostStandardPage.find(town, outpostId);
        if (plugin == null || town == null || outpost == null || !outpost.isRepaired()) {
            close();
            return;
        }
        // The page shows production as it stands now.
        OutpostResidentsService.count(world, plugin, town, outpost);
        OutpostProduction.Specialty specialty = OutpostResidentsService.specialtyOf(world, outpost);
        TownsfolkSkill skill = OutpostResidentsService.skillOf(specialty);
        int beds = OutpostResidentsService.beds(world, plugin, town, outpost);
        List<String> residents = OutpostResidentsService.residentKeys(town, outpost);

        c.set("#ResidentsTitle.TextSpans", text("title"));
        c.set("#OutpostName.TextSpans", OutpostRepairService.outpostName(world, outpost));
        c.set("#ResidentsNotice.TextSpans", notice != null ? notice : text("intro.line").param("town", town.getDisplayName()));
        c.set("#BedsLine.TextSpans", text("beds").param("used", Integer.toString(residents.size())).param("beds", Integer.toString(beds)));

        // ---- people ----
        c.set("#PeopleHeading.TextSpans", text("people.heading"));
        c.set("#PeopleIntro.TextSpans", text("people.intro"));
        c.clear(PEOPLE);
        List<OutpostResidentsService.Candidate> rows = OutpostResidentsService.candidates(world, plugin, town, outpost);
        for (int i = 0; i < rows.size(); i++) {
            OutpostResidentsService.Candidate who = rows.get(i);
            c.append(PEOPLE, diamond ? "Aetherhaven/OutpostResidentRow_Diamond.ui" : "Aetherhaven/OutpostResidentRow.ui");
            String row = PEOPLE + "[" + i + "]";
            c.set(row + " #PersonPortrait.AssetPath", who.portrait());
            c.set(row + " #PersonName.TextSpans", Message.raw(who.name()));
            c.set(row + " #PersonPosting.TextSpans", text("posting." + who.posting()));
            c.set(row + " #PersonWhy.TextSpans", who.why() != null
                ? text("why." + who.why().name().toLowerCase(Locale.ROOT)).param("beds", Integer.toString(beds))
                : who.houseQuest() && !who.resident() ? text("why.house_quest") : Message.raw(""));
            c.set(row + " #PersonSkillIcon.AssetPath", "UI/Custom/" + (skill == null ? "blocks.png" : skill.icon));
            c.set(row + " #PersonSkillLevel.TextSpans", skill == null ? text("skill.none")
                : text("skill").param("skill", Message.translation("aetherhaven_townsfolk_profile." + skill.id))
                    .param("level", Integer.toString(who.skill())));
            boolean kweebec = com.hexvane.aetherhaven.townsfolk.data.SettlementResidentIdentity.isKweebec(who.characterId());
            Message rate = text("rate.none");
            if (specialty != null) {
                double hourly = OutpostProduction.workerRate(specialty, who.skill(), who.characterId());
                rate = kweebec && hourly == 0 ? text("rate.kweebec_idle")
                    : text(kweebec && "farming".equals(specialty.id()) ? "rate.kweebec_farm" : "rate")
                        .param("rate", String.format(Locale.ROOT, "%.1f", hourly));
            }
            c.set(row + " #PersonRate.TextSpans", rate);
            c.set(row + " #PersonCheck.Value", who.resident());
            c.set(row + " #PersonCheck.Disabled", !who.resident() && who.why() != null);
            e.addEventBinding(CustomUIEventBindingType.ValueChanged, row + " #PersonCheck",
                new EventData().append("Action", "Tick").append("Character", who.characterId())
                    .append("@Ticked", row + " #PersonCheck.Value"), false);
        }
        c.set("#PeopleEmpty.Visible", rows.isEmpty());
        c.set("#PeopleEmpty.TextSpans", text("people.empty"));

        // ---- specialty ----
        c.set("#SpecialtyHeading.TextSpans", text("specialty.heading"));
        c.clear(SPECIALTIES);
        List<OutpostProduction.Specialty> choices = OutpostResidentsService.choices(world, outpost);
        OutpostRecord.Production p = outpost.production();
        long now = OutpostResidentsService.gameNow(world);
        for (int i = 0; i < choices.size(); i++) {
            OutpostProduction.Specialty s = choices.get(i);
            c.append(SPECIALTIES, diamond ? "Aetherhaven/OutpostSpecialtyRow_Diamond.ui" : "Aetherhaven/OutpostSpecialtyRow.ui");
            String row = SPECIALTIES + "[" + i + "]";
            boolean chosen = specialty != null && specialty.id().equals(s.id());
            String icon = diamond ? switch (s.id()) {
                case "mining" -> "Tool_Pickaxe_Iron";
                case "woodcutting" -> "Tool_Hatchet_Iron";
                case "farming" -> "Tool_Hoe_Iron";
                default -> s.icon();
            } : s.icon();
            c.set(row + " #SpecialtyItem.ItemId", icon);
            if (diamond) c.set(row + " #Chosen.Visible", chosen);
            c.set(row + " #SpecialtyName.TextSpans", text("specialty." + s.id()));
            Message note;
            if (chosen && p.idleUntil != null && p.idleUntil > now) {
                note = text("specialty.note.settling");
            } else if (chosen) {
                note = text("specialty.note.chosen." + s.id());
            } else {
                note = specialty == null ? text("specialty.note.pick." + s.id()) : text("specialty.note.change");
            }
            c.set(row + " #SpecialtyNote.TextSpans", diamond ? text("specialty.note.pick." + s.id()) : note);
            e.addEventBinding(CustomUIEventBindingType.Activating, row,
                new EventData().append("Action", "Specialty").append("Specialty", s.id()), false);
        }

        if (diamond) {
            boolean settling = p.idleUntil != null && p.idleUntil > now;
            c.set("#SpecialtyHint.Visible", settling || (specialty != null && choices.size() > 1));
            c.set("#SpecialtyHint.Text", text(settling ? "specialty.note.settling" : "specialty.note.change"));
        }

        // ---- stockpile ----
        c.set("#StockHeading.TextSpans", text("stock.heading"));
        c.clear(STOCK);
        int n = 0;
        for (Map.Entry<String, Integer> good : p.stock().entrySet()) {
            if (good.getValue() <= 0) {
                continue;
            }
            c.append(STOCK, diamond ? "Aetherhaven/OutpostStockRow_Diamond.ui" : "Aetherhaven/OutpostStockRow.ui");
            String row = STOCK + "[" + n++ + "]";
            c.set(row + " #StockItem.ItemId", good.getKey());
            c.set(row + " #StockName.TextSpans", itemName(good.getKey()));
            c.set(row + " #StockCount.TextSpans", Message.raw(Integer.toString(good.getValue())));
        }
        c.set("#StockEmpty.Visible", n == 0);
        c.set("#StockEmpty.TextSpans", specialty == null ? text("stock.empty.no_specialty")
            : residents.isEmpty() ? text("stock.empty.no_residents") : text("stock.empty"));
        int cap = OutpostResidentsService.stacks(town, outpost)[1];
        double share = cap <= 0 ? 0.0 : Math.min(1.0, OutpostResidentsService.filled(outpost) / cap);
        c.set("#StacksLine.TextSpans", cap <= 0 ? text("stock.room.none")
            : text("stock.room").param("percent", Integer.toString((int) Math.ceil(share * 100.0 - 1e-9)))
                .param("stacks", Integer.toString(cap)));
        c.set("#StacksBar.Value", (float) share);
        boolean warehouse = town.hasCompletePlotWithConstruction(plugin.getConstructionCatalog(),
            com.hexvane.aetherhaven.construction.SiteSalvage.WAREHOUSE);
        Message carry = !warehouse ? text("stock.carry.no_warehouse")
            : p.lastCarried != null && p.lastCarried > 0 ? text("stock.carry.last").param("count", Integer.toString(p.lastCarried))
            : text("stock.carry");
        c.set("#CarryLine.TextSpans", carry);
        c.set("#TakeButton.TextSpans", text("button.take"));
        c.set("#TakeButton.Disabled", p.total() <= 0 || !town.playerCanOpenContainers(playerRef.getUuid()));
        c.set("#DoneButton.TextSpans", text("button.back"));
        if (choices.isEmpty() && p.total() == 0) {
            c.set("#SpecialtyHeading.Visible", false);
            c.set("#StockHeading.Visible", false);
            c.set("#StockEmpty.Visible", false);
            c.set("#StacksLine.Visible", false);
            c.set("#StacksBar.Visible", false);
            c.set("#TakeButton.Visible", false);
            c.set("#CarryLine.TextSpans", text("settlement.residents"));
        }
        e.addEventBinding(CustomUIEventBindingType.Activating, "#TakeButton", new EventData().append("Action", "Take"), false);
        e.addEventBinding(CustomUIEventBindingType.Activating, "#DoneButton", new EventData().append("Action", "Done"), false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull PageData data) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World world = store.getExternalData().getWorld();
        TownManager tm = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm == null ? null : tm.getTown(townId);
        OutpostRecord outpost = OutpostStandardPage.find(town, outpostId);
        if (plugin == null || town == null || outpost == null || data.action == null
            || !town.hasMemberOrOwner(playerRef.getUuid())) {
            close();
            return;
        }
        switch (data.action) {
            case "Done" -> {
                OutpostStandardPage.open(ref, store, townId, outpostId, null);
                return;
            }
            case "Tick" -> {
                if (data.character != null && data.ticked != null) {
                    notice = OutpostResidentsService.setResident(world, plugin, town, outpost, data.character, data.ticked).message();
                }
            }
            case "Specialty" -> {
                if (data.specialty != null) {
                    notice = OutpostResidentsService.chooseSpecialty(world, plugin, town, outpost, data.specialty).message();
                }
            }
            case "Take" -> {
                int taken = OutpostResidentsService.take(world, plugin, store, ref, playerRef.getUuid(), town, outpost);
                notice = taken < 0 ? OutpostResidentsService.text("stockpile.no_permission")
                    : taken == 0 ? OutpostResidentsService.text("stockpile.bag_full")
                    : OutpostResidentsService.text("stockpile.took").param("count", Integer.toString(taken)).param("left", "0");
            }
            default -> {
            }
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder ev = new UIEventBuilder();
        build(ref, cmd, ev, store);
        sendUpdate(cmd, ev, false);
    }

    public static final class PageData {
        public static final BuilderCodec<PageData> CODEC = BuilderCodec.builder(PageData.class, PageData::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action)
            .add()
            .append(new KeyedCodec<>("Character", Codec.STRING), (d, v) -> d.character = v, d -> d.character)
            .add()
            .append(new KeyedCodec<>("Specialty", Codec.STRING), (d, v) -> d.specialty = v, d -> d.specialty)
            .add()
            .append(new KeyedCodec<>("@Ticked", Codec.BOOLEAN), (d, v) -> d.ticked = v, d -> d.ticked)
            .add()
            .build();

        @Nullable
        private String action;
        @Nullable
        private String character;
        @Nullable
        private String specialty;
        @Nullable
        private Boolean ticked;
    }
}
