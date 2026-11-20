package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.GoldCoinPayment;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;

/** {@code /ah test mail}: the letters load, every key and item they name exists, and a fixture mailbox works. Read-only. */
final class MailTestCheck extends AbstractAsyncCommand {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static final String LANG_RESOURCE = "Server/Languages/en-US/aetherhaven_mail.lang";

    MailTestCheck() {
        super("mail", "Check the Mail letters, their text and items, and a fixture delivery");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Nonnull
    @Override
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        String result;
        try {
            result = run();
        } catch (RuntimeException e) {
            result = "Mail check: FAIL at run: " + e;
        }
        ctx.sendMessage(Message.raw(result));
        LOGGER.atInfo().log(result);
        return CompletableFuture.completedFuture(null);
    }

    @Nonnull
    static String run() {
        MailCatalog catalog = MailCatalog.get();
        if (catalog.all().size() < 18) {
            return "Mail check: FAIL at catalog: only " + catalog.all().size() + " letters loaded";
        }
        Set<String> keys = langKeys();
        if (keys.isEmpty()) {
            return "Mail check: FAIL at lang: " + LANG_RESOURCE + " not found";
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        for (MailLetter letter : catalog.all()) {
            for (String key : List.of(letter.subjectLangKey(), letter.bodyLangKey())) {
                if (!keys.contains(key)) {
                    return "Mail check: FAIL at lang: " + letter.id() + " names missing key " + key;
                }
            }
            for (MailLetter.Attachment attachment : letter.items()) {
                if (Item.getAssetMap().getAsset(attachment.itemId()) == null) {
                    return "Mail check: FAIL at items: " + letter.id() + " encloses unknown item " + attachment.itemId();
                }
            }
            if (plugin != null && plugin.getVillagerDefinitionCatalog().byNpcRoleId(letter.sender()) == null) {
                return "Mail check: FAIL at sender: " + letter.id() + " is from unknown villager " + letter.sender();
            }
        }
        if (letterGoldItemMissing()) {
            return "Mail check: FAIL at items: gold coin item " + GoldCoinPayment.coinItemId() + " missing";
        }
        if (Item.getAssetMap().getAsset(MailBootstrap.MAILBOX_ITEM_ID) == null) {
            return "Mail check: FAIL at items: " + MailBootstrap.MAILBOX_ITEM_ID + " missing";
        }
        TownMail fixture = new TownMail();
        TownMail.Box box = fixture.box("mail-check-fixture");
        MailPolicy.Morning morning = new MailPolicy.Morning("spring", 1, 1L, 1, Map.of(), List.of());
        List<MailPolicy.Delivery> due = MailPolicy.dueInTheMorning(catalog.all(), morning, box::wasSent);
        if (due.isEmpty() || !MailPolicy.WELCOME.equals(due.get(0).letter().trigger().type())) {
            return "Mail check: FAIL at fixture: the welcome letter was not first on a new member's first morning";
        }
        for (MailPolicy.Delivery delivery : due) {
            box.deliver(delivery, -100L);
        }
        List<MailPolicy.Delivery> again = MailPolicy.dueInTheMorning(catalog.all(), morning, box::wasSent);
        if (!again.isEmpty()) {
            return "Mail check: FAIL at fixture: " + again.size() + " letters would be sent twice";
        }
        return "Mail check: PASS. " + catalog.all().size() + " letters, every key and item found, fixture delivered "
            + due.size() + " letters once with " + box.unread() + " unread.";
    }

    private static boolean letterGoldItemMissing() {
        return Item.getAssetMap().getAsset(GoldCoinPayment.coinItemId()) == null;
    }

    @Nonnull
    private static Set<String> langKeys() {
        Set<String> keys = new HashSet<>();
        try (InputStream in = MailTestCheck.class.getClassLoader().getResourceAsStream(LANG_RESOURCE)) {
            if (in == null) {
                return keys;
            }
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                int eq = line.indexOf('=');
                if (eq > 0 && !line.startsWith("#")) {
                    keys.add("aetherhaven_mail." + line.substring(0, eq).trim());
                }
            }
        } catch (java.io.IOException e) {
            return new HashSet<>();
        }
        return keys;
    }
}
