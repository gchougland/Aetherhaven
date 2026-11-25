package com.hexvane.aetherhaven.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.hexvane.aetherhaven.post.MailboxFlags;
import com.hexvane.aetherhaven.post.MailboxOwner;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A member's villager letters, as the mailbox flag reads them: unread raises it, an untaken gift shows the parcel. */
final class VillagerMailFlagsTest {
    private static final java.util.function.Predicate<String> ALL = id -> true;

    private static String flag(List<TownMail.Entry> letters, java.util.function.Predicate<String> shown) {
        return MailboxFlags.stateFor(VillagerMailFlags.summarize(letters, shown));
    }

    @Test
    void aLetterFollowsTheFlagFromDeliveryToEmpty() {
        TownMail.Entry welcome = TownMail.Entry.of(1, "welcome_lyren", 10L, false, true);
        assertEquals(StateData.NULL_STATE_ID, flag(List.of(), ALL), "an empty box: flag down");
        assertEquals(MailboxOwner.STATE_MAIL, flag(List.of(welcome), ALL), "delivered, unread: flag up");
        welcome.setRead(true);
        assertEquals(StateData.NULL_STATE_ID, flag(List.of(welcome), ALL), "read, nothing enclosed: flag down");
    }

    @Test
    void aGiftKeepsTheParcelUntilItIsTaken() {
        TownMail.Entry gift = TownMail.Entry.of(2, "level2_lyren", 10L, false, false);
        assertEquals(MailboxOwner.STATE_PARCEL, flag(List.of(gift), ALL), "a gift waits, even unread");
        gift.setRead(true);
        assertEquals(MailboxOwner.STATE_PARCEL, flag(List.of(gift), ALL), "read but the gift is still inside");
        gift.setClaimed(true);
        assertEquals(StateData.NULL_STATE_ID, flag(List.of(gift), ALL), "taken: flag down");
    }

    @Test
    void aLetterThePageCannotShowNeverHoldsTheFlag() {
        TownMail.Entry gone = TownMail.Entry.of(3, "removed_pack_letter", 10L, false, false);
        TownMail.Entry known = TownMail.Entry.of(4, "welcome_lyren", 10L, true, true);
        assertEquals(StateData.NULL_STATE_ID, flag(List.of(gone, known), "welcome_lyren"::equals));
    }

    @Test
    void summaryCarriesOnlyVillagerFields() {
        MailboxFlags.Waiting w = VillagerMailFlags.summarize(
            List.of(TownMail.Entry.of(1, "a", 1L, false, true), TownMail.Entry.of(2, "b", 1L, true, false)), ALL);
        assertEquals(new MailboxFlags.Waiting(false, false, true, true), w);
    }
}
