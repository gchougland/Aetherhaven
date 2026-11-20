package com.hexvane.aetherhaven.museum;

import com.google.gson.JsonObject;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.dialogue.DialogueActionBatchResult;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The town dialogue "What is this?" (DESIGN 5.3, Animal Crossing): asked of the Curator with a catalogue item in the
 * hand, it answers with that exhibit's room, or says it is already on show there, or that the museum does not collect
 * it. OWNER: m2-fix-letters (the words wave).
 *
 * <p>The Curator's dialogue calls the action {@link #DIALOGUE_ACTION}; the dialogue closes and Hobart's answer is a chat
 * line, because a dialogue action cannot write the next node's text.
 */
public final class MuseumWhatIsThis {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    /** The dialogue action id the Curator's "What is this?" line calls. */
    public static final String DIALOGUE_ACTION = "museum_what_is_this";
    static final String L = "aetherhaven_museum_letters.";

    private MuseumWhatIsThis() {}

    /** Called once from MuseumBootstrap.register during plugin setup. */
    static void register(@Nonnull AetherhavenPlugin core) {
        core.getDialogueActionRegistry().register(DIALOGUE_ACTION, MuseumWhatIsThis::answer);
    }

    /** World thread of the dialogue. */
    private static void answer(
        @Nonnull JsonObject action, @Nonnull Ref<EntityStore> player, @Nonnull Store<EntityStore> store,
        @Nonnull DialogueActionBatchResult out, @Nullable Ref<EntityStore> npc
    ) {
        if (!player.isValid()) {
            return;
        }
        PlayerRef playerRef = store.getComponent(player, PlayerRef.getComponentType());
        if (playerRef == null) {
            return;
        }
        TownVillagerBinding binding = npc == null || !npc.isValid() ? null : store.getComponent(npc, TownVillagerBinding.getComponentType());
        UUID townId = binding == null ? null : binding.getTownId();
        ItemStack hand = InventoryComponent.getItemInHand(store, player);
        String itemId = ItemStack.isEmpty(hand) ? null : hand.getItemId();
        Message said = say(townId, itemId);
        out.setCloseDialogue(true);
        out.setAfterClose(() -> playerRef.sendMessage(said));
    }

    /** What Hobart answers for this item in this town's museum. Any thread that may read the town record. */
    @Nonnull
    static Message say(@Nullable UUID townId, @Nullable String itemId) {
        if (itemId == null) {
            LOG.atInfo().log("Museum what is this: empty hand");
            return Message.translation(L + "whatIsThis.empty");
        }
        Message item = UiMaterialLabels.itemNameMessage(itemId);
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        MuseumSeat found = null;
        for (MuseumSeat seat : plan.seats()) {
            if (itemId.equals(seat.itemId())) {
                found = seat;
                break;
            }
        }
        if (found == null) {
            LOG.atInfo().log("Museum what is this: %s is not collected", itemId);
            return Message.translation(L + "whatIsThis.none").param("item", item);
        }
        MuseumPlanGenerator.Room room = plan.room(found.roomId());
        Message roomName = room == null ? Message.raw(found.roomId()) : MuseumScreenUse.roomName(room);
        TownRecord town = townId == null ? null : MuseumScreenUse.town(townId);
        TownMuseum museum = town == null ? null : town.peekMuseum();
        boolean shown = museum != null && museum.donation(found.wingId(), itemId) != null;
        LOG.atInfo().log("Museum what is this: %s belongs in room %s (wing %s), %s", itemId, found.roomId(), found.wingId(),
            shown ? "already on show" : "still missing");
        return Message.translation(L + (shown ? "whatIsThis.shown" : "whatIsThis.room")).param("item", item).param("room", roomName);
    }
}
