package com.hexvane.aetherhaven.trophies;

import com.hexvane.aetherhaven.AetherhavenConstants;
import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hexvane.aetherhaven.ui.UiMaterialLabels;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;

/**
 * Watches each town's active festival from the outside (the festival code is not touched): marks members who are in
 * the territory while it runs, awards its trophy when it stops being the active festival, and hands waiting trophies
 * to players who are online with room in the pack. World thread only.
 */
public final class TrophyService {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String LANG = "aetherhaven_trophies.";
    /**
     * Players already told this session that a trophy is waiting for room, as {@code townId:playerUuid}. Only spares
     * them a toast every game minute; nothing is lost when it is forgotten on a restart.
     */
    private static final Set<String> TOLD_WAITING = ConcurrentHashMap.newKeySet();

    private TrophyService() {}

    /** One pass over every town of this world. Changes town records and packs only; never touches a chunk. */
    public static void tick(@Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
        if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.FESTIVAL_TROPHIES)) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        WorldTimeResource wtr = store.getResource(WorldTimeResource.getResourceType());
        if (wtr == null) {
            return;
        }
        long year = AetherhavenCalendar.from(wtr.getGameDateTime()).year();
        Map<UUID, Ref<EntityStore>> here = new LinkedHashMap<>();
        for (PlayerRef player : world.getPlayerRefs()) {
            Ref<EntityStore> ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store) {
                here.put(player.getUuid(), ref);
            }
        }
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : new ArrayList<>(tm.allTowns())) {
            if (!world.getName().equals(town.getWorldName())) {
                continue;
            }
            try {
                tickTown(store, tm, town, year, here);
            } catch (RuntimeException e) {
                LOGGER.atWarning().withCause(e).log("Festival trophy pass failed for town %s", town.getTownId());
            }
        }
    }

    private static void tickTown(
        @Nonnull Store<EntityStore> store,
        @Nonnull TownManager tm,
        @Nonnull TownRecord town,
        long year,
        @Nonnull Map<UUID, Ref<EntityStore>> here
    ) {
        String active = town.getActiveFestivalId();
        if (TrophyRules.trophyItemId(active) == null) {
            active = null;
        }
        if (active == null && town.peekTrophies() == null) {
            // A town that has never held a festival with a trophy keeps no trophy state at all.
            return;
        }
        TownTrophies state = town.getTrophies();
        List<String> present = new ArrayList<>();
        if (active != null) {
            for (Map.Entry<UUID, Ref<EntityStore>> entry : here.entrySet()) {
                if (!town.hasMemberOrOwner(entry.getKey())) {
                    continue;
                }
                TransformComponent transform = store.getComponent(entry.getValue(), TransformComponent.getComponentType());
                if (transform != null && TownTerritoryClaims.containsBlock(
                    town, (int) Math.floor(transform.getPosition().x), (int) Math.floor(transform.getPosition().z))) {
                    present.add(entry.getKey().toString());
                }
            }
        }
        TrophyRules.Outcome outcome = TrophyRules.observe(state, active, year, present, id -> isMember(town, id));
        boolean changed = outcome.changed();

        List<Handed> handed = new ArrayList<>();
        List<PlayerRef> stillWaiting = new ArrayList<>();
        for (Map.Entry<UUID, Ref<EntityStore>> entry : here.entrySet()) {
            String id = entry.getKey().toString();
            if (!state.hasWaiting(id)) {
                continue;
            }
            Ref<EntityStore> ref = entry.getValue();
            Player player = store.getComponent(ref, Player.getComponentType());
            PlayerRef identity = store.getComponent(ref, PlayerRef.getComponentType());
            if (player == null || identity == null) {
                continue;
            }
            int waitingBefore = state.getWaiting().size();
            for (TownTrophies.Waiting given : TrophyRules.handOver(state, id, w -> give(player, ref, store, w))) {
                handed.add(new Handed(entry.getKey(), ref, identity, given));
            }
            // Also true when only a broken entry was dropped from the list.
            changed |= state.getWaiting().size() != waitingBefore;
            String toldKey = town.getTownId() + ":" + id;
            if (!state.hasWaiting(id)) {
                TOLD_WAITING.remove(toldKey);
            } else if (TOLD_WAITING.add(toldKey)) {
                stillWaiting.add(identity);
            }
        }
        if (changed) {
            tm.updateTown(town);
        }
        // Toasts and the event go out only after the record is saved.
        for (Handed h : handed) {
            TownTrophies.Waiting w = h.entry();
            CuriosityEvents.post(
                CuriosityEvents.TROPHY_AWARDED, town.getTownId(), h.uuid(),
                Map.of("festivalId", w.getFestivalId(), "itemId", w.getItemId()));
            Message toast = Message.translation(LANG + "toast.awarded")
                .param("festival", Message.translation(TrophyRules.festivalNameKey(w.getFestivalId())))
                .param("item", UiMaterialLabels.itemNameMessage(w.getItemId()));
            NotificationUtil.sendNotification(h.identity().getPacketHandler(), toast, NotificationStyle.Success);
            UiSoundEffects.play2dUi(h.ref(), store, AetherhavenConstants.EVENT_TITLE_SHORT_SUCCESS_SOUND_ID);
        }
        for (PlayerRef identity : stillWaiting) {
            // Said once per session; after that the hand-over is retried quietly every game minute.
            NotificationUtil.sendNotification(
                identity.getPacketHandler(), Message.translation(LANG + "toast.waiting"), NotificationStyle.Warning);
        }
    }

    /** Puts one trophy in the pack. False when the item is unknown or nothing fitted; the trophy then keeps waiting. */
    private static boolean give(
        @Nonnull Player player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
        @Nonnull TownTrophies.Waiting entry
    ) {
        if (!itemExists(entry.getItemId())) {
            return false;
        }
        ItemStackTransaction tx = player.giveItem(new ItemStack(entry.getItemId(), 1), ref, store);
        return tx.succeeded() && ItemStack.isEmpty(tx.getRemainder());
    }

    static boolean itemExists(@Nonnull String itemId) {
        return Item.getAssetMap().getAsset(itemId) != null;
    }

    private static boolean isMember(@Nonnull TownRecord town, @Nonnull String playerUuid) {
        try {
            return town.hasMemberOrOwner(UUID.fromString(playerUuid));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private record Handed(
        @Nonnull UUID uuid, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef identity, @Nonnull TownTrophies.Waiting entry
    ) {}
}
