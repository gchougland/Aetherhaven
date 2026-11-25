package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import org.joml.Vector3d;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.AetherhavenInteractiveCustomUIPage;
import com.hexvane.aetherhaven.ui.NpcPortraitProvider;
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
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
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

    public MailboxPage(@Nonnull PlayerRef player, @Nullable UUID townId) {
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
        if (!appended) {
            b.append(DOC);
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
        TownRecord town = town(store);
        UUID player = playerRef.getUuid();
        if (town == null || player == null || !town.hasMemberOrOwner(player)) {
            b.set("#Summary.TextSpans", Message.translation(LANG + "page.title"));
            b.set("#TownName.Text", "");
            showEmpty(b, Message.translation(LANG + "page.noTown"));
            return;
        }
        String townName = town.getDisplayName() == null ? "" : town.getDisplayName();
        b.set("#TownName.Text", townName);
        TownMail mail = town.peekMail();
        TownMail.Box box = mail == null ? null : mail.peekBox(player.toString());
        List<TownMail.Entry> letters = new ArrayList<>(box == null ? List.of() : box.letters());
        letters.removeIf(entry -> MailCatalog.get().byId(entry.letterId()) == null);
        java.util.Collections.reverse(letters);
        int unread = 0;
        for (TownMail.Entry entry : letters) {
            if (!entry.isRead()) {
                unread++;
            }
        }
        if (letters.isEmpty()) {
            b.set("#Summary.TextSpans", Message.translation(LANG + "page.summaryNone"));
            showEmpty(b, Message.join(
                Message.translation(LANG + "page.empty"), Message.raw(" "), Message.translation(LANG + "page.emptyHint")));
            return;
        }
        b.set(
            "#Summary.TextSpans",
            Message.translation(LANG + "page.summary").param("unread", String.valueOf(unread)).param("count", String.valueOf(letters.size()))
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
        for (int i = 0; i < letters.size(); i++) {
            TownMail.Entry entry = letters.get(i);
            MailLetter letter = MailCatalog.get().byId(entry.letterId());
            b.append("#Letters", ROW);
            String row = "#Letters[" + i + "]";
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
            b.append("#Tiles", TILE);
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
        Message gift = Message.translation(LANG + "page.giftFallback");
        String giftId = entry.params().get("gift");
        Item item = giftId == null ? null : Item.getAssetMap().getAsset(giftId);
        if (item != null) {
            gift = Message.translation(item.getTranslationKey());
        }
        return Message.translation(letter.bodyLangKey()).param("town", townName).param("villager", villagerName).param("gift", gift);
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
        if (town != null && player != null && plugin != null && town.hasMemberOrOwner(player) && data.action != null) {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(store.getExternalData().getWorld(), plugin);
            TownMail.Box box = town.getMail().box(player.toString());
            switch (data.action) {
                case "Select" -> {
                    selected = parse(data.key);
                    TownMail.Entry entry = box.find(selected);
                    if (entry != null && !entry.isRead()) {
                        entry.setRead(true);
                        tm.updateTown(town);
                    }
                }
                case "TakeAll" -> {
                    TownMail.Entry entry = box.find(selected);
                    MailLetter letter = entry == null ? null : MailCatalog.get().byId(entry.letterId());
                    Player p = store.getComponent(ref, Player.getComponentType());
                    TransformComponent at = store.getComponent(ref, TransformComponent.getComponentType());
                    if (entry != null && letter != null && p != null && at != null && !entry.isClaimed()) {
                        entry.setClaimed(true);
                        entry.setRead(true);
                        tm.updateTown(town);
                        List<ItemStack> stacks = new ArrayList<>();
                        for (String[] tile : attachments(letter)) {
                            if (Item.getAssetMap().getAsset(tile[0]) != null) {
                                stacks.add(new ItemStack(tile[0], Integer.parseInt(tile[1])));
                            }
                        }
                        // What does not fit in the bags drops at the player's feet, so nothing is lost.
                        PlotMaterialDepositService.refundItemStacksToPlayer(p, ref, store, stacks, new Vector3d(at.getPosition()));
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
            .build();
        String action;
        String key;
    }
}
