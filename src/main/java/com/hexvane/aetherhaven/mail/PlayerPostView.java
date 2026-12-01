package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hexvane.aetherhaven.inventory.InventoryMaterials;
import com.hexvane.aetherhaven.museum.MuseumStacks;
import com.hexvane.aetherhaven.post.Custody;
import com.hexvane.aetherhaven.post.MailboxFlags;
import com.hexvane.aetherhaven.post.MailboxOwner;
import com.hexvane.aetherhaven.post.PlayerDirectory;
import com.hexvane.aetherhaven.post.PostBootstrap;
import com.hexvane.aetherhaven.post.PostDesk;
import com.hexvane.aetherhaven.post.PostHands;
import com.hexvane.aetherhaven.post.PostRules;
import com.hexvane.aetherhaven.post.PostService;
import com.hexvane.aetherhaven.post.PostStore;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockPosition;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Player mail on the Mailbox page (design B.2): the Letters and Write tabs, player letters among the villager ones, the
 * Write form with the bag to choose from, Take all, Throw away and Block for player letters, and the shared mailbox's
 * "Make this my mailbox". Held by {@link MailboxPage}, which stays the owner's page and calls in here.
 */
final class PlayerPostView {
    private final boolean diamond;

    private static final String WRITE_FORM = "#WriteSlot[0] ";
    static final String WRITE_DOC = "Aetherhaven/MailboxWrite.ui";
    static final String PICK_DOC = "Aetherhaven/MailboxStackPicker.ui";
    static final String BLOCKED_ROW_DOC = "Aetherhaven/MailboxBlockedRow.ui";
    static final String EMBLEM = "UI/Custom/Aetherhaven/MailPlayerEmblem.png";
    private static final String LANG = MailService.LANG;
    /** The post's own sounds: a letter unfolding, the quill on Send, the wax seal once it is sent. */
    static final String SOUND_LETTER_OPEN = "Aetherhaven_Post_Letter_Open";
    static final String SOUND_QUILL = "Aetherhaven_Post_Quill";
    static final String SOUND_SEAL = "Aetherhaven_Post_Seal";
    /** Enclosure slots on the Write form. */
    static final int SLOTS = 4;

    /** One stack chosen for the letter: the slot, the stack as it was when chosen, and how many go. */
    private record Enclosure(short slot, @Nonnull ItemStack chosen, int quantity) {}

    private final PlayerRef playerRef;
    @Nullable
    private BlockPosition mailbox;
    private boolean mailboxResolved;
    private final Runnable refresh;
    private boolean writeTab;
    private boolean writeAppended;
    @Nullable
    private String selected;
    private String to = "";
    private String subject = "";
    private String body = "";
    private final List<Enclosure> enclosures = new ArrayList<>();
    private int gold;
    private boolean busy;
    @Nullable
    private Message notice;
    /** Set when the text fields must be cleared or filled from the server on the next update. */
    private boolean pushFields;

    PlayerPostView(@Nonnull PlayerRef playerRef, @Nullable BlockPosition mailbox, @Nonnull Runnable refresh) {
        var styles = com.hexvane.aetherhaven.ui.PlayerUiStyle.available();
        diamond = styles != null && styles.usesDiamond(playerRef);
        this.playerRef = playerRef;
        this.mailbox = mailbox;
        this.refresh = refresh;
    }

    String document(String classic, String diamondDocument) {
        return diamond ? diamondDocument : classic;
    }

    static boolean on() {
        return PostDesk.enabled() && PostService.live() != null;
    }

    /** A full build starts from an empty page. */
    void reset() {
        writeAppended = false;
        pushFields = true;
    }

    boolean writeTab() {
        return writeTab && on();
    }

    @Nullable
    String selected() {
        return selected;
    }

    void clearSelection() {
        selected = null;
        notice = null;
    }

    /** The actions this view answers. */
    static boolean handles(@Nullable String action) {
        return action != null && (action.startsWith("P") || action.equals("Tab") || action.startsWith("W") || action.equals("Claim"));
    }

    // ---------------------------------------------------------------------------------------------------------- frame

    /** Tabs, the board's two faces, the paper's two faces, the shared mailbox note. Every fill. */
    void frame(@Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store, boolean firstAppend) {
        boolean on = on();
        if (firstAppend) {
            e.addEventBinding(CustomUIEventBindingType.Activating, "#TabLetters", EventData.of("Action", "Tab").append("Key", "Letters"), false);
            e.addEventBinding(CustomUIEventBindingType.Activating, "#TabWrite", EventData.of("Action", "Tab").append("Key", "Write"), false);
            e.addEventBinding(CustomUIEventBindingType.Activating, "#Block", EventData.of("Action", "PBlock"), false);
            e.addEventBinding(CustomUIEventBindingType.Activating, "#ClaimBox", EventData.of("Action", "Claim"), false);
            b.set("#TabLettersText.TextSpans", Message.translation(LANG + "post.tabLetters"));
            b.set("#TabWriteText.TextSpans", Message.translation(LANG + "post.tabWrite"));
            b.set("#ClaimText.TextSpans", Message.translation(LANG + "post.makeMine"));
            b.set("#BagTitle.TextSpans", Message.translation(LANG + "write.bagTitle"));
            b.set("#BagHint.TextSpans", Message.translation(LANG + "write.bagHint").param("max", String.valueOf(maxStacks())));
        }
        boolean write = writeTab();
        b.set("#Tabs.Visible", on);
        b.set("#TabLettersOn.Visible", !write);
        b.set("#TabLettersBar.Visible", !write);
        b.set("#TabWriteOn.Visible", write);
        b.set("#TabWriteBar.Visible", write);
        b.set("#LettersHead.Visible", !write);
        b.set("#LetterScroll.Visible", !write);
        b.set("#BagPanel.Visible", write);
        if (write) {
            b.set("#EmptyNote.Visible", false);
        }
        b.set("#WriteSlot.Visible", write);
        b.set("#Block.Visible", false);
        b.set("#Notice.Visible", notice != null && !write);
        b.set("#Notice.TextSpans", notice == null || write ? Message.raw("") : notice);
        frameMailbox(b, store);
    }

    /** The shared mailbox's note and "Make this my mailbox". */
    private void frameMailbox(@Nonnull UICommandBuilder b, @Nonnull Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        resolveMailbox(world);
        UUID me = playerRef.getUuid();
        boolean showClaim = false;
        Message note = null;
        if (mailbox != null && me != null && on()) {
            MailboxOwner owner = MailboxOwner.at(world, mailbox.x, mailbox.y, mailbox.z);
            if (owner == null) {
                // Placed before mailboxes had owners: give it the (empty) component so its flag is looked after.
                BlockPosition at = mailbox;
                world.execute(() -> {
                    if (MailboxOwner.at(world, at.x, at.y, at.z) == null) {
                        MailboxOwner.set(world, at.x, at.y, at.z, null);
                    }
                });
            }
            UUID who = owner == null ? null : owner.owner();
            List<UUID> members = MailboxFlags.townMembersAt(world, mailbox.x, mailbox.z);
            if (who == null) {
                showClaim = members.contains(me);
                note = MailboxFlags.someoneHasPost(world, mailbox.x, mailbox.z, members, PostService.live(), PostDesk.enabled())
                    ? Message.translation(LANG + "post.someoneHasPost") : Message.translation(LANG + "post.shared");
            } else if (who.equals(me)) {
                note = Message.translation(LANG + "post.yours");
            } else {
                PlayerDirectory dir = PostBootstrap.directory();
                String name = dir == null ? null : dir.nameOf(who);
                note = Message.translation(LANG + "post.theirs").param("name", name == null ? "?" : name);
            }
        }
        b.set("#SharedNote.Visible", note != null);
        b.set("#SharedNote.TextSpans", note == null ? Message.raw("") : note);
        b.set("#ClaimBox.Visible", showClaim);
    }

    /** The page may have been opened on a filler cell of the tall mailbox: use its base cell. */
    private void resolveMailbox(@Nonnull World world) {
        if (mailbox != null && !mailboxResolved) {
            int[] base = MailboxOwner.baseOf(world, mailbox.x, mailbox.y, mailbox.z);
            mailbox = new BlockPosition(base[0], base[1], base[2]);
            mailboxResolved = true;
        }
    }

    // ------------------------------------------------------------------------------------------------------ letters tab

    /** This player's delivered letters, newest first; empty when player mail is off. */
    @Nonnull
    List<PostStore.Letter> letters() {
        PostService post = PostService.live();
        UUID me = playerRef.getUuid();
        return post == null || me == null || !PostDesk.enabled() ? List.of() : post.inbox(me);
    }

    int unread(@Nonnull List<PostStore.Letter> letters) {
        int n = 0;
        for (PostStore.Letter l : letters) {
            if (!l.read()) {
                n++;
            }
        }
        return n;
    }

    /** Appends the player letters at the top of the list, rows {@code 0 .. letters.size()-1}. */
    void appendRows(@Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull List<PostStore.Letter> letters, @Nonnull String rowDoc) {
        PostService post = PostService.live();
        for (int i = 0; i < letters.size(); i++) {
            PostStore.Letter l = letters.get(i);
            b.append("#Letters", rowDoc);
            String row = "#Letters[" + i + "]";
            b.set(row + " #Portrait.AssetPath", EMBLEM);
            b.set(row + " #RowSubject.TextSpans", Message.raw(l.subject()));
            b.set(row + " #RowSender.TextSpans", Message.translation(LANG + "page.from").param("name", nameOr(l.fromName())));
            b.set(row + " #UnreadMark.Visible", !l.read());
            String parcel = post == null ? null : parcelIcon(l, post);
            b.set(row + " #GiftMark.Visible", l.read() && parcel != null);
            if (parcel != null) {
                b.set(row + " #GiftMark.ItemId", parcel);
            }
            b.set(row + " #Cell.Disabled", l.id().equals(selected));
            e.addEventBinding(CustomUIEventBindingType.Activating, row + " #Cell", EventData.of("Action", "PSelect").append("Key", l.id()), false);
        }
    }

    /** The chosen player letter on the paper. Returns false when nothing is chosen (the page shows its own blank). */
    boolean fillPaper(@Nonnull UICommandBuilder b, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String tileDoc) {
        PostService post = PostService.live();
        PostStore.Letter l = selected == null || post == null ? null : post.store().get(selected);
        UUID me = playerRef.getUuid();
        if (l == null || me == null || !me.equals(l.to()) || l.deleted()) {
            selected = null;
            return false;
        }
        Custody.Entry entry = PostStore.entryOf(l, post.ledger());
        boolean parcel = PostStore.hasParcel(l, post.ledger());
        boolean opening = entry != null && entry.state() == Custody.State.CLAIMING;
        b.set("#EmptyNote.Visible", false);
        b.set("#EmptyArt.Visible", false);
        b.set("#Paper.Visible", true);
        b.set("#LetterFaceSlot.Visible", true);
        b.set("#SealMark.Visible", true);
        b.set("#LetterFace.Visible", true);
        b.set("#LetterFace.AssetPath", EMBLEM);
        b.set("#LetterEnvelope.Visible", false);
        b.set("#Subject.TextSpans", Message.raw(l.subject()));
        b.set("#From.TextSpans", Message.translation(LANG + "page.from").param("name", nameOr(l.fromName())));
        long days = Math.max(0L, (System.currentTimeMillis() - l.sentAt()) / PostRules.DAY);
        b.set("#Day.TextSpans", days == 0 ? Message.translation(LANG + "post.sentToday")
            : Message.translation(LANG + "post.sentDaysAgo").param("days", String.valueOf(days)));
        b.set("#Body.TextSpans", Message.raw(l.body()));
        b.set("#Actions.Visible", true);
        List<String[]> tiles = new ArrayList<>();
        if (entry != null) {
            for (String s : entry.stacks()) {
                ItemStack stack = MuseumStacks.decode(s);
                if (stack != null) {
                    tiles.add(new String[] {stack.getItemId(), String.valueOf(stack.getQuantity())});
                }
            }
            if (entry.gold() > 0) {
                tiles.add(0, new String[] {GoldCoinPayment.coinItemId(), String.valueOf(entry.gold())});
            }
        }
        b.set("#EnclosedTitle.TextSpans", Message.translation(LANG + (tiles.isEmpty() ? "page.nothingEnclosed"
            : opening ? "post.beingOpened" : "page.enclosed")));
        for (int i = 0; i < tiles.size(); i++) {
            b.append("#Tiles", tileDoc);
            String tile = "#Tiles[" + i + "]";
            b.set(tile + " #TileIcon.ItemId", tiles.get(i)[0]);
            b.set(tile + " #TileCount.Text", tiles.get(i)[1]);
            b.set(tile + " #TileTaken.Visible", !parcel);
        }
        b.set("#TakeAll.Disabled", !parcel || busy);
        b.set("#TakeAllIcon.ItemId", tiles.isEmpty() ? MailboxPage.ENVELOPE_ITEM : tiles.get(0)[0]);
        boolean canThrow = entry == null || !entry.holdsGoods();
        b.set("#Delete.Disabled", !canThrow);
        b.set("#DeleteText.Visible", canThrow);
        b.set("#DeleteTextOff.Visible", !canThrow);
        b.set("#Delete.TooltipTextSpans", canThrow ? Message.raw("") : Message.translation(LANG + "page.deleteLocked"));
        boolean blocked = PostDesk.blocks(ref, store, l.from());
        b.set("#Block.Visible", true);
        b.set("#BlockText.TextSpans", Message.translation(LANG + (blocked ? "post.unblock" : "post.block")));
        return true;
    }

    // -------------------------------------------------------------------------------------------------------- write tab

    void fillWrite(@Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        if (!writeAppended) {
            b.append("#WriteSlot", document(WRITE_DOC, "Aetherhaven/MailboxWrite_Diamond.ui"));
            writeAppended = true;
            bindWrite(e);
            b.set(WRITE_FORM + "#WTitle.TextSpans", Message.translation(LANG + "write.title"));
            b.set(WRITE_FORM + "#WToLabel.TextSpans", Message.translation(LANG + "write.to"));
            b.set(WRITE_FORM + "#WSubjectLabel.TextSpans", Message.translation(LANG + "write.subject"));
            b.set(WRITE_FORM + "#WBodyLabel.TextSpans", Message.translation(LANG + "write.message"));
            b.set(WRITE_FORM + "#WEncLabel.TextSpans", Message.translation(LANG + "write.enclosed"));
            b.set(WRITE_FORM + "#WSendText.TextSpans", Message.translation(LANG + "write.send"));
            pushFields = true;
        }
        b.set("#Paper.Visible", false);
        if (pushFields) {
            b.set(WRITE_FORM + "#WTo.Value", to);
            b.set(WRITE_FORM + "#WSubject.Value", subject);
            b.set(WRITE_FORM + "#WBody.Value", body);
            pushFields = false;
        }
        fillRecipient(b);
        CombinedItemContainer bag = PostHands.bag(store, ref);
        dropStale(bag);
        int max = maxStacks();
        for (int i = 0; i < SLOTS; i++) {
            String p = WRITE_FORM + "#WEnc" + i;
            Enclosure enc = i < enclosures.size() ? enclosures.get(i) : null;
            b.set(p + ".Visible", i < max);
            b.set(p + "Icon.Visible", enc != null);
            if (enc != null) {
                b.set(p + "Icon.ItemId", enc.chosen().getItemId());
            }
            b.set(p + "Count.Text", enc == null ? "" : String.valueOf(enc.quantity()));
            b.set(p + "Less.Disabled", enc == null || enc.quantity() <= 1);
            b.set(p + "More.Disabled", enc == null || enc.quantity() >= enc.chosen().getQuantity());
            b.set(p + "Drop.Disabled", enc == null);
        }
        long carried = bag == null ? 0 : InventoryMaterials.count(bag, GoldCoinPayment.coinItemId());
        gold = (int) Math.min(gold, carried - carried % PostRules.GOLD_STEP);
        gold = Math.max(0, gold);
        b.set(WRITE_FORM + "#WGoldAmount.Text", String.valueOf(gold));
        b.set(WRITE_FORM + "#WGoldLess.Disabled", gold <= 0);
        b.set(WRITE_FORM + "#WGoldMore.Disabled", PostRules.stepGold(gold, 1, carried) == gold);
        b.set(WRITE_FORM + "#WGoldCarry.TextSpans", Message.translation(LANG + "write.goldCarry").param("gold", String.valueOf(gold))
            .param("carried", String.valueOf(carried)));
        b.set(WRITE_FORM + "#WNotice.TextSpans", notice == null ? Message.raw("") : notice);
        b.set(WRITE_FORM + "#WSend.Disabled", busy);
        fillBag(b, e, bag);
        fillBlocked(b, e, PostDesk.blockedBy(ref, store));
    }

    /** The Blocked list under the bag: a row per blocked player with Unblock, or a line saying there is nobody. */
    private void fillBlocked(@Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nonnull List<UUID> blocked) {
        PlayerDirectory dir = PostBootstrap.directory();
        b.set("#BlockedTitle.TextSpans", Message.translation(LANG + "write.blockedTitle").param("count", String.valueOf(blocked.size())));
        b.set("#BlockedEmpty.Visible", blocked.isEmpty());
        b.set("#BlockedEmpty.TextSpans", Message.translation(LANG + "write.blockedNone"));
        b.set("#BlockedScroll.Visible", !blocked.isEmpty());
        b.clear("#BlockedList");
        for (int i = 0; i < blocked.size(); i++) {
            UUID who = blocked.get(i);
            b.append("#BlockedList", document(BLOCKED_ROW_DOC, "Aetherhaven/MailboxBlockedRow_Diamond.ui"));
            String p = "#BlockedList[" + i + "]";
            b.set(p + " #BlockedFace.AssetPath", EMBLEM);
            b.set(p + " #BlockedName.Text", nameOr(dir == null ? null : dir.nameOf(who)));
            b.set(p + " #BlockedUnblockText.TextSpans", Message.translation(LANG + "post.unblock"));
            e.addEventBinding(CustomUIEventBindingType.Activating, p + " #BlockedUnblock", fields("WUnblock").append("Key", who.toString()), false);
        }
    }

    private void bindWrite(@Nonnull UIEventBuilder e) {
        e.addEventBinding(CustomUIEventBindingType.ValueChanged, WRITE_FORM + "#WTo", fields("WTyped"), false);
        e.addEventBinding(CustomUIEventBindingType.Activating, WRITE_FORM + "#WSend", fields("WSend"), false);
        e.addEventBinding(CustomUIEventBindingType.Activating, WRITE_FORM + "#WGoldLess", fields("WGold").append("Key", "-1"), false);
        e.addEventBinding(CustomUIEventBindingType.Activating, WRITE_FORM + "#WGoldMore", fields("WGold").append("Key", "1"), false);
        for (int i = 0; i < SLOTS; i++) {
            e.addEventBinding(CustomUIEventBindingType.Activating, WRITE_FORM + "#WEnc" + i + "Less", fields("WLess").append("Key", String.valueOf(i)), false);
            e.addEventBinding(CustomUIEventBindingType.Activating, WRITE_FORM + "#WEnc" + i + "More", fields("WMore").append("Key", String.valueOf(i)), false);
            e.addEventBinding(CustomUIEventBindingType.Activating, WRITE_FORM + "#WEnc" + i + "Drop", fields("WDrop").append("Key", String.valueOf(i)), false);
            e.addEventBinding(CustomUIEventBindingType.Activating, WRITE_FORM + "#WSug" + i, fields("WSuggest").append("Key", String.valueOf(i)), false);
        }
    }

    /** Event data that also carries what is typed, so nothing typed is lost when the page updates. */
    @Nonnull
    private static EventData fields(@Nonnull String action) {
        return EventData.of("Action", action).append("@To", WRITE_FORM + "#WTo.Value").append("@Subject", WRITE_FORM + "#WSubject.Value").append("@Body", WRITE_FORM + "#WBody.Value");
    }

    private void fillRecipient(@Nonnull UICommandBuilder b) {
        PlayerDirectory dir = PostBootstrap.directory();
        UUID me = playerRef.getUuid();
        String typed = to.trim();
        PlayerDirectory.Lookup found = dir == null || typed.isEmpty() ? null : dir.find(typed);
        Message status;
        if (typed.isEmpty()) {
            status = Message.translation(LANG + "write.toHint");
        } else if (found == null) {
            status = Message.translation(LANG + "refuse.unknownName");
        } else if (found.best().uuid().equals(me)) {
            status = Message.translation(LANG + "refuse.self");
        } else if (found.ambiguous()) {
            status = Message.translation(LANG + "write.toAmbiguous").param("days", String.valueOf(dir.daysSinceSeen(found.best().uuid())));
        } else {
            long days = dir.daysSinceSeen(found.best().uuid());
            status = days <= 0 ? Message.translation(LANG + "write.toSeenToday").param("name", found.best().name())
                : Message.translation(LANG + "write.toSeenDays").param("name", found.best().name()).param("days", String.valueOf(days));
        }
        b.set(WRITE_FORM + "#WToStatus.TextSpans", status);
        b.set(WRITE_FORM + "#WToFace.AssetPath", found == null ? "UI/Custom/Pages/Memories/MissingIcon.png" : EMBLEM);
        List<PlayerDirectory.Entry> suggestions = dir == null ? List.of() : new ArrayList<>(dir.suggest(typed, SLOTS + 1));
        suggestions.removeIf(s -> s.uuid().equals(me) || s.lowerName().equals(PlayerDirectory.lower(typed)));
        b.set(WRITE_FORM + "#WSuggest.Visible", !suggestions.isEmpty());
        for (int i = 0; i < SLOTS; i++) {
            boolean has = i < suggestions.size();
            b.set(WRITE_FORM + "#WSug" + i + ".Visible", has);
            b.set(WRITE_FORM + "#WSug" + i + "Text.Text", has ? suggestions.get(i).name() : "");
        }
    }

    /** The bag on the left: every stack that may travel, coins aside. Clicking one encloses it or takes it back out. */
    private void fillBag(@Nonnull UICommandBuilder b, @Nonnull UIEventBuilder e, @Nullable CombinedItemContainer bag) {
        b.clear("#Bag");
        if (bag == null) {
            return;
        }
        int row = 0;
        for (short i = 0; i < bag.getCapacity(); i++) {
            ItemStack s = bag.getItemStack(i);
            if (s == null || s.isEmpty() || GoldCoinPayment.coinItemId().equals(s.getItemId())
                || !PostRules.canTravel(s.getItemId(), PostHands.tagsOf(s.getItemId()))) {
                continue;
            }
            Enclosure enc = enclosureAt(i);
            b.append("#Bag", document(PICK_DOC, "Aetherhaven/MailboxStackPicker_Diamond.ui"));
            String p = "#Bag[" + row + "]";
            b.set(p + " #PickIcon.ItemId", s.getItemId());
            Item item = Item.getAssetMap().getAsset(s.getItemId());
            b.set(p + " #PickName.TextSpans", item == null ? Message.raw(s.getItemId()) : Message.translation(item.getTranslationKey()));
            b.set(p + " #PickCount.TextSpans", enc == null ? Message.raw("x" + s.getQuantity())
                : Message.translation(LANG + "write.pickPart").param("n", String.valueOf(enc.quantity())).param("of", String.valueOf(s.getQuantity())));
            b.set(p + " #PickTaken.Visible", enc != null);
            e.addEventBinding(CustomUIEventBindingType.Activating, p + " #PickCell", fields("WPick").append("Key", String.valueOf(i)), false);
            row++;
        }
    }

    @Nullable
    private Enclosure enclosureAt(short slot) {
        for (Enclosure e : enclosures) {
            if (e.slot() == slot) {
                return e;
            }
        }
        return null;
    }

    /** Forgets a chosen stack whose slot now holds something else. */
    private void dropStale(@Nullable CombinedItemContainer bag) {
        enclosures.removeIf(e -> {
            ItemStack now = bag == null ? null : bag.getItemStack(e.slot());
            return now == null || now.isEmpty() || !now.getItemId().equals(e.chosen().getItemId());
        });
    }

    private static int maxStacks() {
        return Math.min(SLOTS, PostDesk.limits().maxStacks());
    }

    // ----------------------------------------------------------------------------------------------------------- events

    void handle(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull String action, @Nullable String key,
        @Nullable String typedTo, @Nullable String typedSubject, @Nullable String typedBody) {
        if (typedTo != null) {
            to = typedTo;
        }
        if (typedSubject != null) {
            subject = typedSubject;
        }
        if (typedBody != null) {
            body = typedBody;
        }
        UUID me = playerRef.getUuid();
        World world = store.getExternalData().getWorld();
        if (!on() && !action.startsWith("P")) {
            writeTab = false;
            return;
        }
        switch (action) {
            case "Tab" -> {
                writeTab = "Write".equals(key);
                notice = null;
            }
            case "PSelect" -> {
                selected = key;
                notice = null;
                PostService post = PostService.live();
                PostStore.Letter l = key == null || post == null ? null : post.store().get(key);
                if (l != null) UiSoundEffects.play2dUi(ref, store, SOUND_LETTER_OPEN);
                if (l != null && me != null && me.equals(l.to()) && !l.read()) {
                    post.markRead(key).thenRun(() -> world.execute(() -> {
                        MailboxFlags.syncNear(world);
                        refresh.run();
                    }));
                }
            }
            case "PTakeAll" -> takeAll(ref, store, me, world);
            case "PDelete" -> {
                PostService post = PostService.live();
                if (post != null && selected != null && me != null) {
                    String id = selected;
                    post.delete(id, me).thenAccept(ok -> world.execute(() -> {
                        if (ok) {
                            selected = null;
                        }
                        refresh.run();
                    }));
                }
            }
            case "PBlock" -> {
                PostService post = PostService.live();
                PostStore.Letter l = selected == null || post == null ? null : post.store().get(selected);
                if (l != null && me != null) {
                    boolean block = !PostDesk.blocks(ref, store, l.from());
                    PostDesk.setBlocked(ref, store, me, l.from(), block);
                    notice = Message.translation(LANG + (block ? "post.blocked" : "post.unblocked")).param("name", nameOr(l.fromName()));
                }
            }
            case "Claim" -> {
                resolveMailbox(world);
                if (mailbox != null && me != null && MailboxFlags.townMembersAt(world, mailbox.x, mailbox.z).contains(me)) {
                    MailboxOwner current = MailboxOwner.at(world, mailbox.x, mailbox.y, mailbox.z);
                    if (current == null || current.owner() == null) {
                        MailboxOwner.set(world, mailbox.x, mailbox.y, mailbox.z, me);
                        MailboxFlags.sync(world, mailbox.x, mailbox.y, mailbox.z, PostService.live(), PostDesk.enabled());
                    }
                }
            }
            case "WUnblock" -> {
                UUID other = PostDesk.parseBlocked(key, PostDesk.blockedBy(ref, store));
                if (other != null && me != null) {
                    PostDesk.setBlocked(ref, store, me, other, false);
                    PlayerDirectory dir = PostBootstrap.directory();
                    notice = Message.translation(LANG + "post.unblocked").param("name", nameOr(dir == null ? null : dir.nameOf(other)));
                }
            }
            case "WTyped" -> notice = null;
            case "WSuggest" -> {
                PlayerDirectory dir = PostBootstrap.directory();
                List<PlayerDirectory.Entry> list = dir == null ? List.of() : new ArrayList<>(dir.suggest(to.trim(), SLOTS + 1));
                list.removeIf(s -> s.uuid().equals(me) || s.lowerName().equals(PlayerDirectory.lower(to.trim())));
                int i = parse(key);
                if (i >= 0 && i < list.size()) {
                    to = list.get(i).name();
                    pushFields = true;
                }
            }
            case "WPick" -> pick(store, ref, (short) parse(key));
            case "WLess", "WMore" -> {
                int i = parse(key);
                if (i >= 0 && i < enclosures.size()) {
                    Enclosure enc = enclosures.get(i);
                    int q = enc.quantity() + ("WMore".equals(action) ? 1 : -1);
                    q = Math.max(1, Math.min(enc.chosen().getQuantity(), q));
                    enclosures.set(i, new Enclosure(enc.slot(), enc.chosen(), q));
                }
            }
            case "WDrop" -> {
                int i = parse(key);
                if (i >= 0 && i < enclosures.size()) {
                    enclosures.remove(i);
                }
            }
            case "WGold" -> {
                CombinedItemContainer bag = PostHands.bag(store, ref);
                long carried = bag == null ? 0 : InventoryMaterials.count(bag, GoldCoinPayment.coinItemId());
                gold = PostRules.stepGold(gold, parse(key), carried);
            }
            case "WSend" -> send(ref, store, world);
            default -> {}
        }
    }

    private void pick(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, short slot) {
        notice = null;
        Enclosure existing = enclosureAt(slot);
        if (existing != null) {
            enclosures.remove(existing);
            return;
        }
        if (enclosures.size() >= maxStacks()) {
            notice = Message.translation(LANG + "refuse.tooManyStacks").param("max", String.valueOf(maxStacks()));
            return;
        }
        CombinedItemContainer bag = PostHands.bag(store, ref);
        ItemStack s = bag == null || slot < 0 ? null : bag.getItemStack(slot);
        if (s == null || s.isEmpty()) {
            return;
        }
        enclosures.add(new Enclosure(slot, s, s.getQuantity()));
    }

    private void send(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull World world) {
        if (busy) {
            return;
        }
        List<PostHands.Pick> picks = new ArrayList<>();
        for (Enclosure enc : enclosures) {
            String encoded = MuseumStacks.encode(enc.chosen().withQuantity(enc.quantity()));
            if (encoded == null) {
                notice = Message.translation(LANG + "refuse.cannotTravel");
                return;
            }
            picks.add(new PostHands.Pick(enc.slot(), enc.quantity(), encoded));
        }
        busy = true;
        UiSoundEffects.play2dUi(ref, store, SOUND_QUILL);
        notice = Message.translation(LANG + "write.sending");
        PostDesk.send(ref, store, playerRef, new PostDesk.Form(to, subject, body, picks, gold)).whenComplete((sent, error) -> world.execute(() -> {
            busy = false;
            if (error != null || sent == null) {
                notice = Message.translation(LANG + "refuse.unavailable");
            } else if (sent.refusal() != null) {
                notice = refusal(sent.refusal(), sent.recipientName(), 0);
            } else if (sent.outcome() == PostService.Outcome.DONE) {
                notice = Message.translation(LANG + "write.sent").param("name", nameOr(sent.recipientName()));
                if (ref.isValid()) UiSoundEffects.play2dUi(ref, ref.getStore(), SOUND_SEAL);
                toastRecipient(sent.recipientName());
                to = "";
                subject = "";
                body = "";
                enclosures.clear();
                gold = 0;
                pushFields = true;
                MailboxFlags.syncNear(world);
            } else if (sent.outcome() == PostService.Outcome.PENDING) {
                notice = Message.translation(LANG + "write.pending");
                enclosures.clear();
                gold = 0;
            } else {
                notice = Message.translation(LANG + "refuse.unavailable");
            }
            refresh.run();
        }));
    }

    private void takeAll(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nullable UUID me, @Nonnull World world) {
        if (busy || selected == null || me == null) {
            return;
        }
        busy = true;
        PostDesk.claim(ref, store, me, selected).whenComplete((taken, error) -> world.execute(() -> {
            busy = false;
            if (error != null || taken == null) {
                notice = Message.translation(LANG + "refuse.unavailable");
            } else if (taken.refusal() != null) {
                notice = refusal(taken.refusal(), null, taken.roomNeeded());
            } else if (taken.outcome() == PostService.Outcome.PENDING) {
                notice = Message.translation(LANG + "post.takePending");
            } else {
                notice = Message.translation(LANG + "post.taken");
                MailboxFlags.syncNear(world);
            }
            refresh.run();
        }));
    }

    @Nonnull
    static Message refusal(@Nonnull PostRules.Refusal r, @Nullable String name, int room) {
        return Message.translation(LANG + r.langKey()).param("name", nameOr(name)).param("count", String.valueOf(Math.max(1, room)))
            .param("max", String.valueOf(maxStacks())).param("subjectMax", String.valueOf(PostRules.SUBJECT_MAX))
            .param("bodyMax", String.valueOf(PostRules.BODY_MAX));
    }

    /** A short notice to the recipient when they are online (design B.2, receiving). */
    private void toastRecipient(@Nullable String recipientName) {
        PlayerDirectory dir = PostBootstrap.directory();
        PlayerDirectory.Lookup found = dir == null || recipientName == null ? null : dir.find(recipientName);
        PlayerRef online = found == null ? null : com.hypixel.hytale.server.core.universe.Universe.get().getPlayer(found.best().uuid());
        if (online != null) {
            com.hypixel.hytale.server.core.util.NotificationUtil.sendNotification(online.getPacketHandler(),
                Message.translation(LANG + "toast.player.new").param("name", nameOr(playerRef.getUsername())),
                com.hypixel.hytale.protocol.packets.interface_.NotificationStyle.Default);
        }
    }

    @Nullable
    private static String parcelIcon(@Nonnull PostStore.Letter l, @Nonnull PostService post) {
        if (!PostStore.hasParcel(l, post.ledger())) {
            return null;
        }
        Custody.Entry e = PostStore.entryOf(l, post.ledger());
        if (e == null) {
            return null;
        }
        for (String s : e.stacks()) {
            String id = MuseumStacks.itemIdOf(s);
            if (id != null && Item.getAssetMap().getAsset(id) != null) {
                return id;
            }
        }
        return GoldCoinPayment.coinItemId();
    }

    @Nonnull
    private static String nameOr(@Nullable String name) {
        return name == null || name.isBlank() ? "?" : name;
    }

    private static int parse(@Nullable String key) {
        try {
            return key == null ? -1 : Integer.parseInt(key.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
