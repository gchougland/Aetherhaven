package com.hexvane.aetherhaven.post;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The mailbox flag rule (villager letters count too) and unblocking a sender from the Write tab's Blocked list. */
final class MailboxFlagsTest {
    private static final Executor DIRECT = Runnable::run;
    private static final UUID ME = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID PENPAL = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final UUID GUS = UUID.fromString("00000000-0000-0000-0000-0000000000c3");

    @Test
    void everyCombinationFollowsTheRule() {
        for (int bits = 0; bits < 16; bits++) {
            boolean unreadLetter = (bits & 1) != 0;
            boolean parcel = (bits & 2) != 0;
            boolean unreadVillager = (bits & 4) != 0;
            boolean villagerGift = (bits & 8) != 0;
            String want = parcel || villagerGift ? MailboxOwner.STATE_PARCEL
                : unreadLetter || unreadVillager ? MailboxOwner.STATE_MAIL : StateData.NULL_STATE_ID;
            assertEquals(want, MailboxFlags.stateFor(new MailboxFlags.Waiting(unreadLetter, parcel, unreadVillager, villagerGift)),
                "combination " + bits);
        }
    }

    @Test
    void villagerLettersAloneMoveTheFlag() {
        assertEquals(StateData.NULL_STATE_ID, MailboxFlags.stateFor(MailboxFlags.Waiting.NONE), "nothing waiting: flag down");
        assertEquals(MailboxOwner.STATE_MAIL, MailboxFlags.stateFor(new MailboxFlags.Waiting(false, false, true, false)),
            "an unread villager letter raises the flag");
        assertEquals(MailboxOwner.STATE_PARCEL, MailboxFlags.stateFor(new MailboxFlags.Waiting(false, false, false, true)),
            "a read villager letter with its gift still inside shows the parcel");
        assertEquals(StateData.NULL_STATE_ID, MailboxFlags.stateFor(new MailboxFlags.Waiting(false, false, false, false)),
            "read and emptied: flag down again");
    }

    @Test
    void aSharedMailboxShowsWhatAnyoneHasWaiting() {
        MailboxFlags.Waiting a = new MailboxFlags.Waiting(false, false, true, false);
        MailboxFlags.Waiting b = new MailboxFlags.Waiting(false, false, false, true);
        assertEquals(MailboxOwner.STATE_MAIL, MailboxFlags.stateFor(MailboxFlags.Waiting.NONE.or(a)));
        assertEquals(MailboxOwner.STATE_PARCEL, MailboxFlags.stateFor(a.or(b)));
        assertTrue(a.or(MailboxFlags.Waiting.NONE).any());
        assertFalse(MailboxFlags.Waiting.NONE.or(MailboxFlags.Waiting.NONE).any());
    }

    @Test
    void unblockTakesOneSenderOffTheListAndTheDirectory(@TempDir Path dir) throws Exception {
        PlayerPostState state = new PlayerPostState();
        assertTrue(state.block(PENPAL));
        assertTrue(state.block(GUS));
        PlayerDirectory directory = PlayerDirectory.open(dir.resolve("players.json"), DIRECT, () -> 1_000L);
        directory.seen(ME, "Me", List.of()).join();
        directory.setBlocked(ME, state.blocked()).join();
        assertTrue(directory.blocks(ME, PENPAL));

        // The Unblock button names PenPal: only someone on the list is accepted.
        UUID chosen = PostDesk.parseBlocked(PENPAL.toString(), state.blocked());
        assertEquals(PENPAL, chosen);
        assertTrue(state.unblock(chosen));
        directory.setBlocked(ME, state.blocked()).join();

        assertEquals(Set.of(GUS), state.blocked());
        assertFalse(directory.blocks(ME, PENPAL), "PenPal can write again");
        assertTrue(directory.blocks(ME, GUS), "Gus stays blocked");
        assertFalse(state.unblock(PENPAL), "a second press changes nothing");

        PlayerPostState loaded = PlayerPostState.CODEC.decode(PlayerPostState.CODEC.encode(state, new ExtraInfo()), new ExtraInfo());
        assertEquals(Set.of(GUS), loaded.blocked(), "the shorter list is what is saved");
    }

    @Test
    void anUnblockForSomeoneNotBlockedIsIgnored() {
        Set<UUID> blocked = Set.of(GUS);
        assertNull(PostDesk.parseBlocked(PENPAL.toString(), blocked));
        assertNull(PostDesk.parseBlocked("not-an-id", blocked));
        assertNull(PostDesk.parseBlocked(null, blocked));
        assertEquals(GUS, PostDesk.parseBlocked(" " + GUS + " ", blocked));
    }
}
