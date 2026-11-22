package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;

/**
 * {@code /ah test mailopen}: for testing without a mailbox block. Puts two sample letters (one with a gift) in the
 * caller's box in their active town when it holds fewer than two, then opens the mailbox page.
 */
final class MailOpenCommand extends AbstractPlayerCommand {
    private static final String[] SAMPLES = {"level2_lyren", "birthday_reminder"};

    MailOpenCommand() {
        super("mailopen", "Put two sample letters in your mailbox and open it, without a mailbox block");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    protected void execute(
        @Nonnull CommandContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
        @Nonnull PlayerRef playerRef, @Nonnull World world
    ) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUID uuid = playerRef.getUuid();
        Player player = store.getComponent(ref, Player.getComponentType());
        if (plugin == null || uuid == null || player == null) {
            return;
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = tm.findTownForPlayerInWorld(uuid);
        if (town == null) {
            context.sendMessage(Message.raw("You are not a member of a town in this world."));
            return;
        }
        TownMail.Box box = town.getMail().box(uuid.toString());
        if (box.letters().size() < 2) {
            long day = VillagerReputationService.currentGameEpochDay(store);
            for (String id : SAMPLES) {
                MailLetter letter = MailCatalog.get().byId(id);
                if (letter != null) {
                    box.deliver(new MailPolicy.Delivery(letter, null,
                        Map.of("villager", "Aetherhaven_Innkeeper", "gift", "Food_Bread")), day);
                }
            }
            tm.updateTown(town);
        }
        player.getPageManager().openCustomPage(ref, store, new MailboxPage(playerRef, town.getTownId()));
    }
}
