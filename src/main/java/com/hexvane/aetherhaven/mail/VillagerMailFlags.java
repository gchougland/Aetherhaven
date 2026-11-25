package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.post.MailboxFlags;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.Collection;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Villager letters on the mailbox's flag: an unread one raises it, one whose gift is still inside puts the parcel on the
 * shelf. Reads the town's mail as it is stored; never changes it. A delivery moves the flags of nearby mailboxes at once;
 * the page moves them after a read or a claim, and the post's own five-second check covers the rest.
 */
final class VillagerMailFlags {
    private VillagerMailFlags() {}

    /** Called once from the mail feature's setup, after the mailbox flags are registered. */
    static void register() {
        MailboxFlags.setVillagerPost(VillagerMailFlags::waiting);
        CuriosityEvents.subscribe(CuriosityEvents.MAIL_DELIVERED, event -> {
            if (event.townId() != null) {
                MailboxFlags.syncNearSoon(MailService.homeWorldOf(event.townId()));
            }
        });
    }

    /**
     * What a member's villager letters hold for the flag. Only letters the page can still show count (one whose pack was
     * removed can never be read, so it must not hold the flag up).
     */
    @Nonnull
    static MailboxFlags.Waiting summarize(@Nonnull Collection<TownMail.Entry> letters, @Nonnull Predicate<String> shown) {
        boolean unread = false;
        boolean gift = false;
        for (TownMail.Entry entry : letters) {
            if (entry == null || !shown.test(entry.letterId())) {
                continue;
            }
            unread |= !entry.isRead();
            gift |= !entry.isClaimed();
        }
        return new MailboxFlags.Waiting(false, false, unread, gift);
    }

    /**
     * The player's villager letters in the town the mailbox stands in, or, when it stands outside any of their towns, in
     * the town the Mailbox page would open for them.
     */
    @Nonnull
    static MailboxFlags.Waiting waiting(@Nonnull World world, int x, int z, @Nonnull UUID player) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null) {
            return MailboxFlags.Waiting.NONE;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownContainingBlock(world.getName(), x, z);
        if (town == null || !town.hasMemberOrOwner(player)) {
            town = tm.findTownForPlayerInWorld(player);
        }
        TownMail mail = town == null ? null : town.peekMail();
        TownMail.Box box = mail == null ? null : mail.peekBox(player.toString());
        return box == null ? MailboxFlags.Waiting.NONE : summarize(box.letters(), VillagerMailFlags::shown);
    }

    private static boolean shown(@Nullable String letterId) {
        return letterId != null && MailCatalog.get().byId(letterId) != null;
    }
}
