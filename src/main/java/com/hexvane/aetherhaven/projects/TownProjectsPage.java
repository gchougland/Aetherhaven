package com.hexvane.aetherhaven.projects;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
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
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The town's projects: a card per project and a detail panel to contribute from the player's pack. */
public final class TownProjectsPage extends AetherhavenInteractiveCustomUIPage<TownProjectsPage.Data> {
    private static final int COLUMNS = 2;
    static final String PAGE = "Aetherhaven/ProjectsPage.ui";
    static final String CARD = "Aetherhaven/ProjectsCard.ui";
    static final String CARD_ROW = "Aetherhaven/ProjectsCardRow.ui";
    static final String NEED = "Aetherhaven/ProjectsNeed.ui";
    /** The page's own lines. */
    static final String LANG = "aetherhaven_projects.page.";

    private record Context(TownManager manager, TownRecord town, CombinedItemContainer inventory, int level) {}

    private final UUID townId;
    private final ProjectSource source;
    private String selected;
    private Message note;
    /** The player is in Creative: every row can be filled without carrying anything. */
    private boolean creative;
    private final boolean diamond;
    private boolean appended;

    public TownProjectsPage(@Nonnull PlayerRef player, @Nonnull UUID townId) {
        this(player, townId, ProjectSource.BOARD, null);
    }

    /** A page over any set of projects, opened on {@code select} when it is one of them. */
    public TownProjectsPage(@Nonnull PlayerRef player, @Nonnull UUID townId, @Nonnull ProjectSource source, @Nullable String select) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Data.CODEC);
        var styles = PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(player);
        this.townId = townId;
        this.source = source;
        this.selected = select;
    }

    @Nullable
    private Context current(Ref<EntityStore> ref, Store<EntityStore> store) {
        var plugin = AetherhavenPlugin.get();
        if (plugin == null || ref == null || !ref.isValid()) return null;
        var manager = AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin);
        var town = manager.getTown(townId);
        var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.EVERYTHING);
        if (town == null || inventory == null || !town.hasMemberOrOwner(playerRef.getUuid())) return null;
        return new Context(manager, town, inventory, TownPopulation.levelFor(TownPopulation.count(town)));
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder b, UIEventBuilder e, Store<EntityStore> store) {
        var c = current(ref, store);
        if (c != null) {
            int gift = TownProjectsService.deliverGifts(c.manager(), c.town(), playerRef.getUuid(), c.inventory());
            if (gift > 0) note = text("giftThanks").param("gold", Integer.toString(gift));
        }
        fill(ref, b, e, store);
    }

    private boolean fill(Ref<EntityStore> ref, UICommandBuilder b, UIEventBuilder e, Store<EntityStore> store) {
        var c = current(ref, store);
        if (c == null) { close(); return false; }
        creative = isCreative(ref, store);
        if (!appended) {
            b.append(diamond ? "Aetherhaven/ProjectsPage_Diamond.ui" : PAGE);
            appended = true;
            b.set("#ProjectsTitle.TextSpans", source.title());
            b.set("#Intro.TextSpans", source.intro());
        }
        List<ProjectDefinition> projects = source.all();
        @Nullable TownProjects state = c.town().peekProjects();
        if (selected == null || source.byId(selected) == null) selected = projects.isEmpty() ? null : projects.getFirst().id;

        int done = 0;
        for (ProjectDefinition def : projects) if (state != null && state.isCompleted(def.id)) done++;
        b.set("#Summary.TextSpans", text("summary").param("done", Integer.toString(done)).param("total", Integer.toString(projects.size())));
        b.set("#Perks.TextSpans", perkMessageSummary(state));

        b.clear("#Grid");
        for (int index = 0; index < projects.size(); index++) {
            ProjectDefinition def = projects.get(index);
            if (index % COLUMNS == 0) b.append("#Grid", diamond ? "Aetherhaven/ProjectsCardRow_Diamond.ui" : CARD_ROW);
            String row = "#Grid[" + index / COLUMNS + "]";
            b.append(row, diamond ? "Aetherhaven/ProjectsCard_Diamond.ui" : CARD);
            String card = row + "[" + index % COLUMNS + "] #Card";
            boolean finished = state != null && state.isCompleted(def.id);
            boolean locked = !finished && TownProjectRules.lockedReason(def, c.level()) != null;
            float fraction = TownProjectRules.fraction(state, def);
            setIcon(b, card + " #Icon", card + " #IconArt", def);
            b.set(card + " #Name.TextSpans", Message.translation(def.nameLangKey));
            b.set(card + " #Perk.TextSpans", perkMessage(def));
            b.set(card + " #Bar.Value", fraction);
            b.set(card + " #State.TextSpans", finished ? text("finished")
                : locked ? text("opensAt").param("level", Integer.toString(def.minimumTownLevel))
                : text("gathered").param("percent", Integer.toString(Math.round(fraction * 100))));
            b.set(card + " #Stamp.Visible", finished);
            b.set(card + " #StampText.TextSpans", text("stamp"));
            // A locked card cannot be chosen: it is greyed, shaded and says when it opens.
            b.set(card + ".Disabled", locked);
            b.set(card + " #LockShade.Visible", locked);
            b.set(card + " #Chosen.Visible", def.id.equals(selected));
            e.addEventBinding(CustomUIEventBindingType.Activating, card, EventData.of("Action", "Select").append("Key", def.id), false);
        }
        drawDetail(b, e, c, state);
        b.set("#Note.TextSpans", note != null ? note : text(projects.isEmpty() ? "noProjects" : "hint"));
        return true;
    }

    private static boolean isCreative(Ref<EntityStore> ref, Store<EntityStore> store) {
        com.hypixel.hytale.server.core.entity.entities.Player player =
            store.getComponent(ref, com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
        return player != null && player.getGameMode() == com.hypixel.hytale.protocol.GameMode.Creative;
    }

    private void drawDetail(UICommandBuilder b, UIEventBuilder e, Context c, @Nullable TownProjects state) {
        ProjectDefinition def = source.byId(selected);
        b.clear("#Needs");
        if (def == null) {
            b.set("#DetailName.TextSpans", text("noneChosen"));
            b.set("#DetailDesc.TextSpans", Message.raw(""));
            b.set("#DetailPerk.TextSpans", Message.raw(""));
            b.set("#Helpers.TextSpans", Message.raw(""));
            return;
        }
        boolean finished = state != null && state.isCompleted(def.id);
        String locked = TownProjectRules.lockedReason(def, c.level());
        setIcon(b, "#DetailIcon", "#DetailArt", def);
        b.set("#DetailName.TextSpans", Message.translation(def.nameLangKey));
        b.set("#DetailDesc.TextSpans", def.descriptionLangKey == null ? Message.raw("") : Message.translation(def.descriptionLangKey));
        b.set("#DetailPerk.TextSpans", perkMessage(def));
        b.set("#DetailState.TextSpans", finished ? text("detailFinished")
            : locked != null ? text("detailOpensAt").param("level", Integer.toString(def.minimumTownLevel)) : text("detailNeeds"));
        TownProjects.Progress progress = state == null ? null : state.peek(def.id);
        int line = 0;
        String giveWord = com.hexvane.aetherhaven.ui.AetherhavenLanguage.message(playerRef, LANG + "give");
        if (giveWord == null || giveWord.isBlank()) giveWord = "Give";
        for (Map.Entry<String, Integer> need : def.needs().entrySet()) {
            String key = need.getKey();
            int delivered = progress == null ? 0 : Math.min(need.getValue(), progress.delivered().getOrDefault(key, 0));
            if (finished) delivered = need.getValue();
            int have = TownProjectsService.carried(c.inventory(), def, key);
            int remaining = finished ? 0 : TownProjectRules.remaining(state, def, key);
            b.append("#Needs", diamond ? "Aetherhaven/ProjectsNeed_Diamond.ui" : NEED);
            String path = "#Needs[" + line++ + "]";
            ProjectDefinition.Requirement req = requirement(def, key);
            String icon = req == null ? com.hexvane.aetherhaven.economy.GoldCoinPayment.coinItemId() : req.icon();
            b.set(path + " #NeedIcon.ItemId", icon);
            b.set(path + " #NeedName.TextSpans", rowName(req, icon));
            b.set(path + " #NeedCount.Text", delivered + " / " + need.getValue());
            b.set(path + " #NeedCarried.TextSpans", remaining > 0 ? text("carry").param("count", Integer.toString(have)) : text("covered"));
            b.set(path + " #Give.Text", giveWord);
            if (diamond) b.set(path + " #Give.Visible", remaining > 0);
            b.set(path + " #Give.Disabled", remaining <= 0 || (have <= 0 && !creative) || locked != null);
            e.addEventBinding(CustomUIEventBindingType.Activating, path + " #Give",
                EventData.of("Action", "Give").append("Key", def.id + "|" + key), false);
        }
        b.set("#Helpers.TextSpans", helpersMessage(progress));
    }

    /** A project's picture: its painted card art when it has one, else its item's icon. */
    private static void setIcon(UICommandBuilder b, String itemIcon, String art, ProjectDefinition def) {
        String texture = def.cardTexture();
        b.set(itemIcon + ".Visible", texture == null);
        b.set(art + ".Visible", texture != null);
        if (texture != null) b.set(art + ".AssetPath", texture);
        else b.set(itemIcon + ".ItemId", def.iconItemId == null ? "" : def.iconItemId);
    }

    @Nullable
    private static ProjectDefinition.Requirement requirement(ProjectDefinition def, String key) {
        for (ProjectDefinition.Requirement r : def.requirements()) if (r.key().equals(key)) return r;
        return null;
    }

    @Nonnull
    private static Message rowName(@Nullable ProjectDefinition.Requirement req, @Nonnull String icon) {
        if (req == null) return Message.translation("aetherhaven_projects.need.gold");
        if (req.labelLangKey != null && !req.labelLangKey.isBlank()) return Message.translation(req.labelLangKey);
        Item asset = icon.isBlank() ? null : Item.getAssetMap().getAsset(icon);
        if (asset != null && asset.getTranslationKey() != null && !asset.getTranslationKey().isBlank()) {
            return asset.getTranslationMessage();
        }
        return Message.raw(icon);
    }

    @Nonnull
    private static Message perkMessage(@Nonnull ProjectDefinition def) {
        return def.perkLangKey == null || def.perkLangKey.isBlank() ? Message.raw("") : Message.translation(def.perkLangKey);
    }

    @Nonnull
    static Message text(@Nonnull String key) {
        return Message.translation(LANG + key);
    }

    /** The town perks line. */
    @Nonnull
    static Message perkMessageSummary(@Nullable TownProjects state) {
        List<Message> parts = new ArrayList<>();
        if (TownPerks.foodBonus(state) > 0) parts.add(text("perk.food").param("amount", Integer.toString(TownPerks.foodBonus(state))));
        if (TownPerks.tithePercent(state) > 0) parts.add(text("perk.tithe").param("amount", Integer.toString(TownPerks.tithePercent(state))));
        if (TownPerks.productionPercent(state) > 0) parts.add(text("perk.production").param("amount", Integer.toString(TownPerks.productionPercent(state))));
        if (parts.isEmpty()) return text("perksNone");
        List<Message> joined = new ArrayList<>();
        joined.add(text("perksLead"));
        for (int i = 0; i < parts.size(); i++) {
            joined.add(Message.raw(i == 0 ? " " : ", "));
            joined.add(parts.get(i));
        }
        return Message.join(joined.toArray(Message[]::new));
    }

    /** The perks line in plain English, for the console check ({@code /ah test projects}); the page uses lang. */
    @Nonnull
    static String perkSummary(@Nullable TownProjects state) {
        List<String> parts = new ArrayList<>();
        if (TownPerks.foodBonus(state) > 0) parts.add("+" + TownPerks.foodBonus(state) + " food");
        if (TownPerks.tithePercent(state) > 0) parts.add("+" + TownPerks.tithePercent(state) + "% morning tithe");
        if (TownPerks.productionPercent(state) > 0) parts.add(TownPerks.productionPercent(state) + "% faster mine, farm and barn");
        return parts.isEmpty() ? "No town perks yet" : "Town perks: " + String.join(", ", parts);
    }

    @Nonnull
    static Message helpersMessage(@Nullable TownProjects.Progress progress) {
        if (progress == null || progress.contributors().isEmpty()) return text("helpersNone");
        List<String> parts = new ArrayList<>();
        progress.contributors().entrySet().stream()
            .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
            .limit(8)
            .forEach(entry -> parts.add(progress.names().getOrDefault(entry.getKey(), "?") + " (" + entry.getValue() + ")"));
        int more = progress.contributors().size() - 8;
        return more > 0
            ? text("helpersMore").param("names", String.join(", ", parts)).param("more", Integer.toString(more))
            : text("helpers").param("names", String.join(", ", parts));
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        var c = current(ref, store);
        if (c == null || data.action == null) { close(); return; }
        note = null;
        switch (data.action) {
            case "Select" -> { if (source.byId(data.key) != null) selected = data.key; }
            case "Give" -> {
                int bar = data.key == null ? -1 : data.key.indexOf('|');
                ProjectDefinition def = bar < 0 ? null : source.byId(data.key.substring(0, bar));
                if (def != null) {
                    note = Message.raw(source.contribute(store.getExternalData().getWorld(), store, c.manager(), c.town(),
                        playerRef.getUuid(), playerRef.getUsername() == null ? "" : playerRef.getUsername(), c.inventory(), def,
                        data.key.substring(bar + 1), isCreative(ref, store)));
                    int gift = TownProjectsService.deliverGifts(c.manager(), c.town(), playerRef.getUuid(), c.inventory());
                    if (gift > 0) note = Message.join(note, Message.raw(" "), text("giftThanks").param("gold", Integer.toString(gift)));
                }
            }
            default -> {}
        }
        var b = new UICommandBuilder();
        var e = new UIEventBuilder();
        if (fill(ref, b, e, store)) sendUpdate(b, e, false);
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
            .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key).add().build();
        String action, key;
    }
}
