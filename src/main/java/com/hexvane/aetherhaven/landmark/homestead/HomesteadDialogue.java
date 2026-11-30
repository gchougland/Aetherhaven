package com.hexvane.aetherhaven.landmark.homestead;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.Landmarks;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import javax.annotation.Nonnull;

/**
 * The homesteader's dialogue types, owned by this package (stage 7) and registered in the base registries:
 *
 * <ul>
 *   <li>condition {@code homestead.kind} {@code {"kind": "stone"}}: the homestead's kind (which favour it asks);</li>
 *   <li>condition {@code homestead.favour_done}: the favour has been done;</li>
 *   <li>action {@code homestead.do_favour}: hand over the favour's items; goes to node {@code thanks}, or
 *       {@code short} when the player lacks them;</li>
 *   <li>action {@code homestead.invite}: ask them to move to the player's town; closes the dialogue and moves them,
 *       or goes to node {@code no_room}, {@code no_town}, {@code no_permission}, {@code in_town} or
 *       {@code favour_first} and tells the player why.</li>
 * </ul>
 */
final class HomesteadDialogue {
    private HomesteadDialogue() {}

    static void register(@Nonnull AetherhavenPlugin plugin) {
        var conditions = plugin.getDialogueConditionRegistry();
        var actions = plugin.getDialogueActionRegistry();
        conditions.registerIfAbsent("homestead.kind", (c, player, store, npc) -> {
            LandmarkRecord r = HomesteadService.ofNpc(store, npc);
            String want = c.has("kind") ? c.get("kind").getAsString() : "";
            return r != null && HomesteadService.kind(Landmarks.typeOf(r)).equalsIgnoreCase(want);
        });
        conditions.registerIfAbsent("homestead.favour_done", (c, player, store, npc) -> {
            LandmarkRecord r = HomesteadService.ofNpc(store, npc);
            return r != null && HomesteadRules.favourDone(r.homestead());
        });
        actions.registerIfAbsent("homestead.do_favour", (a, player, store, out, npc) -> {
            switch (HomesteadService.doFavour(store, player, npc)) {
                case DONE, ALREADY -> out.goTo("thanks");
                case SHORT -> out.goTo("short");
                case GONE -> out.setCloseDialogue(true);
            }
        });
        actions.registerIfAbsent("homestead.invite", (a, player, store, out, npc) -> {
            HomesteadService.InviteCheck check = HomesteadService.checkInvite(store, player, npc);
            if (check.result() != HomesteadRules.Invite.OK || npc == null) {
                tell(store, player, HomesteadService.refusal(check), NotificationStyle.Warning);
                out.goTo(switch (check.result()) {
                    case NO_ROOM -> "no_room";
                    case NO_TOWN -> "no_town";
                    case NO_PERMISSION -> "no_permission";
                    case ALREADY_IN_TOWN -> "in_town";
                    case FAVOUR_FIRST -> "favour_first";
                    default -> "root";
                });
                return;
            }
            out.setCloseDialogue(true);
            out.setAfterClose(() -> {
                if (!player.isValid() || !npc.isValid()) {
                    return;
                }
                Message refused = HomesteadService.moveToTown(store, player, npc);
                tell(store, player, refused != null ? refused : Message.translation(HomesteadService.LANG + "invite.done"),
                    refused != null ? NotificationStyle.Warning : NotificationStyle.Success);
            });
        });
    }

    static void tell(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nonnull Message message, @Nonnull NotificationStyle style) {
        PlayerRef pr = store.getComponent(player, PlayerRef.getComponentType());
        if (pr != null) {
            NotificationUtil.sendNotification(pr.getPacketHandler(), message, style);
        }
    }
}
