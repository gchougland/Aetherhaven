package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.museum.MuseumSaves;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.NpcPortraitProvider;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One member's mailbox in one town: letters on the left, the chosen letter on paper on the right. */
public final class MailboxPage extends AetherhavenInteractiveCustomUIPage<MailboxPage.Data> {
    private static final String DOC = "Aetherhaven/MailboxPage.ui";
    private static final String ROW = "Aetherhaven/MailboxRow.ui";
    private static final String TILE = "Aetherhaven/MailboxTile.ui";
    private static final String LANG = MailService.LANG;
    /** Shown for a letter whose sender has no portrait. */
    static final String ENVELOPE_ITEM = "Deco_Scroll";

    @Nullable
    private final UUID townId;
    private int selected = -1;
    private boolean appended;
    /** Player mail: the Write tab, player letters, the mailbox's owner. */
    private final PlayerPostView post;
    @Nullable
    private Ref<EntityStore> lastRef;
    @Nullable
    private Store<EntityStore> lastStore;
    /** A line under the letter (villager Take all with a full bag). */
    @Nullable
    private Message villagerNotice;

    public MailboxPage(@Nonnull PlayerRef player, @Nullable UUID townId) {
        this(player, townId, null);
    }

    /** @param mailbox the Mailbox block the page was opened at, or null (opened by command) */
    public MailboxPage(@Nonnull PlayerRef player, @Nullable UUID townId, @Nullable com.hypixel.hytale.protocol.BlockPosition mailbox) {
        super(player, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Data.CODEC);
        this.townId = townId;
        this.post = new PlayerPostView(player, mailbox, this::refresh);
    }

    /** Sends the page again after a send or a claim finished. World thread. */
    private void refresh() {
        Ref<EntityStore> ref = lastRef;
        Store<EntityStore> store = lastStore;
        if (ref == null || store == null || !ref.isValid() || isDismissed()) {
            return;
        }
        UICommandBuilder b = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        fill(ref, b, e, store);
        sendUpdate(b, e, false);
    }

    @Override
    public void build(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store
    ) {
        // A full build starts from an empty page, so the layout must be appended again.
        appended = false;
        post.reset();
        fill(ref, b, e, store);
    }

    @Nullable
    private TownRecord town(@Nonnull Store<EntityStore> store) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || townId == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        return AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).getTown(townId);
    }

    private void fill(
        @Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store
    ) {
        lastRef = ref;
        lastStore = store;
        boolean firstAppend = !appended;
        if (!appended) {
            b.append(post.document(DOC, "Aetherhaven/MailboxPage_Diamond.ui"));
            appended = true;
            e.addEventBinding(CustomUIEventBindingType.Activating, "#TakeAll", EventData.of("Action", "TakeAll"), false);
            e.addEventBinding(CustomUIEventBindingType.Activating, "#Delete", EventData.of("Action", "Delete"), false);
            b.set("#MailTitle.TextSpans", Message.translation(LANG + "page.windowTitle"));
            b.set("#TakeAllText.TextSpans", Message.translation(LANG + "page.takeAll"));
            b.set("#DeleteText.TextSpans", Message.translation(LANG + "page.delete"));
            b.set("#DeleteTextOff.TextSpans", Message.translation(LANG + "page.delete"));
        }
        b.clear("#Letters");
        b.clear("#Tiles");
        post.frame(b, e, store, firstAppend);
        if (post.writeTab()) {
            post.fillWrite(b, e, store, ref);
            return;
        }
        if (villagerNotice != null && post.selected() == null) {
            b.set("#Notice.Visible", true);
            b.set("#Notice.TextSpans", villagerNotice);
        }
        TownRecord town = town(store);
        UUID player = playerRef.getUuid();
        List<com.hexvane.aetherhaven.post.PostStore.Letter> playerLetters = post.letters();
        boolean member = town != null && player != null && town.hasMemberOrOwner(player);
        if (!member && playerLetters.isEmpty()) {
            b.set("#Summary.TextSpans", Message.translation(LANG + "page.title"));
            b.set("#TownName.Text", "");
            showEmpty(b, Message.translation(LANG + (PlayerPostView.on() ? "post.visitorEmpty" : "page.noTown")));
            return;
        }
        String townName = !member || town.getDisplayName() == null ? "" : town.getDisplayName();
        b.set("#TownName.Text", townName);
        TownMail mail = member ? town.peekMail() : null;
        TownMail.Box box = mail == null ? null : mail.peekBox(player.toString());
        List<TownMail.Entry> letters = new ArrayList<>(box == null ? List.of() : box.letters());
        letters.removeIf(entry -> MailCatalog.get().byId(entry.letterId()) == null);
        java.util.Collections.reverse(letters);
        int unread = post.unread(playerLetters);
        for (TownMail.Entry entry : letters) {
            if (!entry.isRead()) {
                unread++;
            }
        }
        if (letters.isEmpty() && playerLetters.isEmpty()) {
            b.set("#Summary.TextSpans", Message.translation(LANG + "page.summaryNone"));
            showEmpty(b, Message.join(
                Message.translation(LANG + "page.empty"), Message.raw(" "), Message.translation(LANG + "page.emptyHint")));
            return;
        }
        b.set(
            "#Summary.TextSpans",
            Message.translation(LANG + "page.summary").param("unread", String.valueOf(unread))
                .param("count", String.valueOf(letters.size() + playerLetters.size()))
        );
        b.set("#EmptyNote.Visible", false);
        b.set("#EmptyArt.Visible", false);
        b.set("#Paper.Visible", true);
        TownMail.Entry chosen = null;
        for (TownMail.Entry entry : letters) {
            if (entry.number() == selected) {
                chosen = entry;
            }
        }
        // Player letters first, then the villagers' (rows after them).
        post.appendRows(b, e, playerLetters, post.document(ROW, "Aetherhaven/MailboxRow_Diamond.ui"));
        int offset = playerLetters.size();
        for (int i = 0; i < letters.size(); i++) {
            TownMail.Entry entry = letters.get(i);
            MailLetter letter = MailCatalog.get().byId(entry.letterId());
            b.append("#Letters", post.document(ROW, "Aetherhaven/MailboxRow_Diamond.ui"));
            String row = "#Letters[" + (offset + i) + "]";
            VillagerDefinition sender = sender(letter);
            if (sender != null) {
                b.set(row + " #Portrait.AssetPath", NpcPortraitProvider.portraitPathForRoleId(sender.getNpcRoleId()));
            } else {
                b.set(row + " #Portrait.Visible", false);
                b.set(row + " #Envelope.Visible", true);
                b.set(row + " #Envelope.ItemId", ENVELOPE_ITEM);
            }
            b.set(row + " #RowSubject.TextSpans", subject(letter, townName));
            b.set(row + " #RowSender.TextSpans", fromLine(sender));
            b.set(row + " #UnreadMark.Visible", !entry.isRead());
            String gift = entry.isClaimed() ? null : firstGiftItem(letter);
            b.set(row + " #GiftMark.Visible", entry.isRead() && gift != null);
            if (gift != null) {
                b.set(row + " #GiftMark.ItemId", gift);
            }
            b.set(row + " #Cell.Disabled", entry == chosen);
            e.addEventBinding(
                CustomUIEventBindingType.Activating, row + " #Cell", EventData.of("Action", "Select").append("Key", String.valueOf(entry.number())), false
            );
        }
        if (post.fillPaper(b, store, ref, post.document(TILE, "Aetherhaven/MailboxTile_Diamond.ui"))) {
            return;
        }
        if (chosen == null) {
            b.set("#Subject.TextSpans", Message.translation(LANG + "page.emptyDetail"));
            b.set("#From.TextSpans", Message.raw(""));
            b.set("#Day.TextSpans", Message.raw(""));
            b.set("#Body.TextSpans", Message.raw(""));
            b.set("#EnclosedTitle.TextSpans", Message.raw(""));
            b.set("#Actions.Visible", false);
            b.set("#LetterFaceSlot.Visible", false);
            b.set("#SealMark.Visible", false);
            return;
        }
        MailLetter letter = MailCatalog.get().byId(chosen.letterId());
        VillagerDefinition sender = sender(letter);
        b.set("#LetterFaceSlot.Visible", true);
        b.set("#SealMark.Visible", true);
        if (sender != null) {
            b.set("#LetterFace.Visible", true);
            b.set("#LetterFace.AssetPath", NpcPortraitProvider.portraitPathForRoleId(sender.getNpcRoleId()));
            b.set("#LetterEnvelope.Visible", false);
        } else {
            b.set("#LetterFace.Visible", false);
            b.set("#LetterEnvelope.Visible", true);
            b.set("#LetterEnvelope.ItemId", ENVELOPE_ITEM);
        }
        b.set("#Subject.TextSpans", subject(letter, townName));
        b.set("#From.TextSpans", fromLine(sender));
        AetherhavenCalendar.CalendarDate date = AetherhavenCalendar.from(LocalDate.ofEpochDay(chosen.day()).atStartOfDay());
        b.set(
            "#Day.TextSpans",
            Message.translation(LANG + "page.day").param("date", date.season().displayName() + " " + date.dayOfSeason())
        );
        b.set("#Body.TextSpans", body(letter, chosen, townName));
        b.set("#Actions.Visible", true);
        List<String[]> tiles = attachments(letter);
        b.set("#EnclosedTitle.TextSpans", Message.translation(LANG + (tiles.isEmpty() ? "page.nothingEnclosed" : "page.enclosed")));
        for (int i = 0; i < tiles.size(); i++) {
            b.append("#Tiles", post.document(TILE, "Aetherhaven/MailboxTile_Diamond.ui"));
            String tile = "#Tiles[" + i + "]";
            b.set(tile + " #TileIcon.ItemId", tiles.get(i)[0]);
            b.set(tile + " #TileCount.Text", tiles.get(i)[1]);
            b.set(tile + " #TileTaken.Visible", chosen.isClaimed());
        }
        b.set("#TakeAll.Disabled", chosen.isClaimed());
        b.set("#TakeAllIcon.ItemId", tiles.isEmpty() ? ENVELOPE_ITEM : tiles.get(0)[0]);
        b.set("#Delete.Disabled", !chosen.isClaimed());
        // A button style cannot fade its words, so a faded twin of the label shows while it cannot be pressed.
        b.set("#DeleteText.Visible", chosen.isClaimed());
        b.set("#DeleteTextOff.Visible", !chosen.isClaimed());
        // A tooltip's text is a string property; a Message must go to its Spans twin or the client disconnects.
        b.set("#Delete.TooltipTextSpans", chosen.isClaimed() ? Message.raw("") : Message.translation(LANG + "page.deleteLocked"));
    }

    private static void showEmpty(@Nonnull UICommandBuilder b, @Nonnull Message text) {
        b.set("#EmptyNote.Visible", true);
        b.set("#Empty.TextSpans", Message.translation(LANG + "page.emptyList"));
        b.set("#EmptyArt.Visible", true);
        b.set("#Paper.Visible", true);
        b.set("#Subject.TextSpans", Message.translation(LANG + "page.emptySubject"));
        b.set("#From.TextSpans", Message.raw(""));
        b.set("#Day.TextSpans", Message.raw(""));
        b.set("#Body.TextSpans", text);
        b.set("#EnclosedTitle.TextSpans", Message.raw(""));
        b.set("#Actions.Visible", false);
        b.set("#LetterFaceSlot.Visible", false);
        b.set("#SealMark.Visible", false);
    }

    @Nullable
    static VillagerDefinition sender(@Nullable MailLetter letter) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (letter == null || plugin == null) {
            return null;
        }
        return plugin.getVillagerDefinitionCatalog().byNpcRoleId(letter.sender());
    }

    @Nonnull
    private static Message fromLine(@Nullable VillagerDefinition sender) {
        String name = sender == null || sender.getDisplayName() == null ? "Aetherhaven" : sender.getDisplayName();
        return Message.translation(LANG + "page.from").param("name", name);
    }

    @Nonnull
    private static Message subject(@Nullable MailLetter letter, @Nonnull String townName) {
        return letter == null ? Message.raw("") : Message.translation(letter.subjectLangKey()).param("town", townName);
    }

    @Nonnull
    static Message body(@Nullable MailLetter letter, @Nonnull TownMail.Entry entry, @Nonnull String townName) {
        return body(letter, entry, townName, id -> Item.getAssetMap().getAsset(id));
    }

    /** @param items looks up the gift item by id */
    @Nonnull
    static Message body(@Nullable MailLetter letter, @Nonnull TownMail.Entry entry, @Nonnull String townName,
            @Nonnull java.util.function.Function<String, Item> items) {
        if (letter == null) {
            return Message.raw("");
        }
        String villagerName = "";
        String role = entry.params().get("villager");
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (role != null && plugin != null) {
            VillagerDefinition def = plugin.getVillagerDefinitionCatalog().byNpcRoleId(role);
            villagerName = def == null || def.getDisplayName() == null ? role : def.getDisplayName();
        }
        String giftId = entry.params().get("gift");
        Item item = giftId == null ? null : items.apply(giftId);
        return Message.translation(letter.bodyLangKey()).param("town", townName).param("villager", villagerName).param("gift", itemName(item));
    }

    /**
     * An item's name as the game shows it. Recipe pages and other items whose name takes arguments
     * ({@code Recipe: {itemName}}) need the item's own name arguments, which only {@link Item#getTranslationMessage()} carries.
     */
    @Nonnull
    static Message itemName(@Nullable Item item) {
        return item == null ? Message.translation(LANG + "page.giftFallback") : item.getTranslationMessage();
    }

    /** Item id and count label for each enclosure, gold first. */
    @Nonnull
    static List<String[]> attachments(@Nullable MailLetter letter) {
        List<String[]> out = new ArrayList<>();
        if (letter == null) {
            return out;
        }
        if (letter.goldCoins() > 0) {
            out.add(new String[] {GoldCoinPayment.coinItemId(), String.valueOf(letter.goldCoins())});
        }
        for (MailLetter.Attachment attachment : letter.items()) {
            out.add(new String[] {attachment.itemId(), String.valueOf(attachment.count())});
        }
        return out;
    }

    @Nullable
    private static String firstGiftItem(@Nullable MailLetter letter) {
        List<String[]> tiles = attachments(letter);
        return tiles.isEmpty() ? null : tiles.get(0)[0];
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        TownRecord town = town(store);
        UUID player = playerRef.getUuid();
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        String action = data.action;
        if (post.selected() != null && ("TakeAll".equals(action) || "Delete".equals(action))) {
            // Take all and Throw away on a player letter.
            action = "P" + action;
        }
        if ("Select".equals(action)) {
            post.clearSelection();
        }
        if ("PSelect".equals(action)) {
            selected = -1;
        }
        if (action != null && !"TakeAll".equals(action)) {
            villagerNotice = null;
        }
        if (PlayerPostView.handles(action)) {
            post.handle(ref, store, action, data.key, data.to, data.subject, data.body);
        } else if (town != null && player != null && plugin != null && town.hasMemberOrOwner(player) && data.action != null) {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin);
            TownMail.Box box = town.getMail().box(player.toString());
            switch (data.action) {
                case "Select" -> {
                    selected = parse(data.key);
                    TownMail.Entry entry = box.find(selected);
                    if (entry != null) UiSoundEffects.play2dUi(ref, store, PlayerPostView.SOUND_LETTER_OPEN);
                    if (entry != null && !entry.isRead()) {
                        entry.setRead(true);
                        tm.updateTown(town);
                        com.hexvane.aetherhaven.post.MailboxFlags.syncNear(store.getExternalData().getWorld());
                    }
                }
                case "TakeAll" -> {
                    TownMail.Entry entry = box.find(selected);
                    MailLetter letter = entry == null ? null : MailCatalog.get().byId(entry.letterId());
                    villagerNotice = null;
                    if (entry != null && letter != null && !entry.isClaimed()) {
                        List<ItemStack> stacks = new ArrayList<>();
                        for (String[] tile : attachments(letter)) {
                            if (Item.getAssetMap().getAsset(tile[0]) != null) {
                                stacks.add(new ItemStack(tile[0], Integer.parseInt(tile[1])));
                            }
                        }
                        // Owner-approved fix (design B.5): refuse when the bag is full instead of dropping at the feet,
                        // and save in the museum's order: give, write the player, mark claimed, save the town now.
                        CombinedItemContainer bag = com.hexvane.aetherhaven.post.PostHands.bag(store, ref);
                        int missing = bag == null ? Math.max(1, stacks.size())
                            : com.hexvane.aetherhaven.post.PostHands.roomNeeded(bag, stacks);
                        if (missing > 0) {
                            villagerNotice = PlayerPostView.refusal(
                                com.hexvane.aetherhaven.post.PostRules.Refusal.NO_ROOM, null, missing);
                        } else {
                            com.hexvane.aetherhaven.post.PostHands.giveAll(bag, stacks);
                            MuseumSaves.playerNow(ref);
                            entry.setClaimed(true);
                            entry.setRead(true);
                            MuseumSaves.townNow(tm, town);
                            com.hexvane.aetherhaven.post.MailboxFlags.syncNear(store.getExternalData().getWorld());
                        }
                    }
                }
                case "Delete" -> {
                    TownMail.Entry entry = box.find(selected);
                    if (entry != null && entry.isClaimed()) {
                        box.letters().remove(entry);
                        selected = -1;
                        tm.updateTown(town);
                    }
                }
                default -> {}
            }
        }
        UICommandBuilder b = new UICommandBuilder();
        UIEventBuilder e = new UIEventBuilder();
        fill(ref, b, e, store);
        sendUpdate(b, e, false);
    }

    private static int parse(@Nullable String key) {
        try {
            return key == null ? -1 : Integer.parseInt(key);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    public static final class Data {
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action)
            .add()
            .append(new KeyedCodec<>("Key", Codec.STRING), (d, v) -> d.key = v, d -> d.key)
            .add()
            .append(new KeyedCodec<>("@To", Codec.STRING), (d, v) -> d.to = v, d -> d.to)
            .add()
            .append(new KeyedCodec<>("@Subject", Codec.STRING), (d, v) -> d.subject = v, d -> d.subject)
            .add()
            .append(new KeyedCodec<>("@Body", Codec.STRING), (d, v) -> d.body = v, d -> d.body)
            .add()
            .build();
        String action;
        String key;
        /** Player mail's Write form: what is typed, sent with every Write tab event. */
        String to;
        String subject;
        String body;
    }
}
