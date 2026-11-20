package com.hexvane.aetherhaven.mail;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.economy.TownEconomyPresence;
import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import com.hexvane.aetherhaven.plugin.AetherhavenFeatures;
import com.hexvane.aetherhaven.plugin.AetherhavenPluginIds;
import com.hexvane.aetherhaven.plugin.CuriosityEvents;
import com.hexvane.aetherhaven.reputation.VillagerReputationService;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownPopulation;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.villager.data.VillagerDefinition;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Carries the letters: the morning round for members who are online, and letters that answer an event at once. */
public final class MailService {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static final String LANG = "aetherhaven_mail.";

    private MailService() {}

    /**
     * Runs every game minute and after every jump of the clock. A member gets one round per game day, the first
     * minute they are online on or after dawn, so sleeping through sunrise or joining at noon loses nothing.
     */
    public static void morningRound(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull AetherhavenPlugin plugin) {
        if (!AetherhavenFeatures.isLoaded(AetherhavenPluginIds.MAIL)) {
            return;
        }
        Set<UUID> online = TownEconomyPresence.onlinePlayers(store);
        if (online.isEmpty()) {
            return;
        }
        long day = VillagerReputationService.currentGameEpochDay(store);
        TownManager manager = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : new ArrayList<>(manager.allTowns())) {
            for (UUID player : online) {
                if (!town.hasMemberOrOwner(player)) {
                    continue;
                }
                TownMail mail = town.peekMail();
                TownMail.Box known = mail == null ? null : mail.peekBox(player.toString());
                if (known != null && known.lastRoundDay() != null && known.lastRoundDay() == day) {
                    continue;
                }
                try {
                    roundFor(plugin, manager, town, player, day);
                } catch (RuntimeException e) {
                    LOGGER.atWarning().withCause(e).log("Mail round failed for town %s", town.getTownId());
                }
            }
        }
    }

    private static void roundFor(
        @Nonnull AetherhavenPlugin plugin, @Nonnull TownManager manager, @Nonnull TownRecord town, @Nonnull UUID player, long day
    ) {
        TownMail.Box box = town.getMail().box(player.toString());
        box.setLastRoundDay(day);
        List<MailPolicy.Delivery> due =
            MailPolicy.dueInTheMorning(MailCatalog.get().all(), morning(plugin, town, player, day), box::wasSent);
        List<String> delivered = new ArrayList<>();
        for (MailPolicy.Delivery delivery : due) {
            box.deliver(delivery, day);
            delivered.add(delivery.letter().id());
        }
        manager.updateTown(town);
        announce(town, player, delivered);
    }

    /** What the morning round needs to know about this member, read from the town and the villager definitions. */
    @Nonnull
    static MailPolicy.Morning morning(@Nonnull AetherhavenPlugin plugin, @Nonnull TownRecord town, @Nonnull UUID player, long day) {
        AetherhavenCalendar.CalendarDate date = AetherhavenCalendar.from(LocalDate.ofEpochDay(day).atStartOfDay());
        Map<String, Integer> reputation = new LinkedHashMap<>();
        Map<String, MailPolicy.Birthday> birthdays = new LinkedHashMap<>();
        for (ResidentNpcRecord resident : town.getResidentNpcRecords()) {
            String role = resident == null ? null : resident.getNpcRoleId();
            VillagerDefinition def = role == null ? null : plugin.getVillagerDefinitionCatalog().byNpcRoleId(role);
            if (def == null) {
                continue;
            }
            UUID entity = resident.getLastEntityUuid();
            if (entity != null) {
                reputation.merge(role, VillagerReputationService.peekReputation(town, player, entity), Math::max);
            }
            AetherhavenCalendar.Season season = def.getBirthdaySeasonOrNull();
            Integer birthday = def.getBirthdayDayOrNull();
            if (season != null && birthday != null) {
                birthdays.put(role, new MailPolicy.Birthday(role, season.displayName(), birthday, lovedItem(def, date.year())));
            }
        }
        int level = TownPopulation.levelFor(TownPopulation.count(town));
        return new MailPolicy.Morning(
            date.season().displayName(), date.dayOfSeason(), date.year(), level, reputation, List.copyOf(birthdays.values())
        );
    }

    /** One thing the villager loves that exists in this game, a different one each year. */
    @Nonnull
    private static String lovedItem(@Nonnull VillagerDefinition def, long year) {
        List<String> real = new ArrayList<>();
        for (String id : def.getGiftLoves()) {
            if (id != null && !id.isBlank() && Item.getAssetMap().getAsset(id) != null) {
                real.add(id);
            }
        }
        return real.isEmpty() ? "" : real.get((int) Math.floorMod(year, (long) real.size()));
    }

    /** A feature said something happened: letters written for that moment arrive at once for the player who did it. */
    static void onEvent(@Nonnull CuriosityEvents.Event event) {
        if (CuriosityEvents.MAIL_DELIVERED.equals(event.type()) || event.townId() == null || event.playerUuid() == null) {
            return;
        }
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        if (plugin == null || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.MAIL)) {
            return;
        }
        boolean any = false;
        for (MailLetter letter : MailCatalog.get().all()) {
            if (MailPolicy.eventMatches(letter, event.type(), event.data())) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        PlayerRef playerRef = Universe.get().getPlayer(event.playerUuid());
        Ref<EntityStore> ref = playerRef == null ? null : playerRef.getReference();
        if (ref == null || !ref.isValid()) {
            return;
        }
        Store<EntityStore> store = ref.getStore();
        World world = store.getExternalData().getWorld();
        TownManager manager = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        TownRecord town = manager.getTown(event.townId());
        if (town == null || !town.hasMemberOrOwner(event.playerUuid())) {
            return;
        }
        TownMail.Box box = town.getMail().box(event.playerUuid().toString());
        long day = VillagerReputationService.currentGameEpochDay(store);
        List<String> delivered = new ArrayList<>();
        int level = TownPopulation.levelFor(TownPopulation.count(town));
        for (MailPolicy.Delivery delivery :
            MailPolicy.dueForEvent(MailCatalog.get().all(), event.type(), event.data(), level, box::wasSent)) {
            box.deliver(delivery, day);
            delivered.add(delivery.letter().id());
        }
        if (delivered.isEmpty()) {
            return;
        }
        manager.updateTown(town);
        announce(town, event.playerUuid(), delivered);
    }

    /** Tells the other features and the player, after the town was saved. */
    private static void announce(@Nonnull TownRecord town, @Nonnull UUID player, @Nonnull List<String> delivered) {
        if (delivered.isEmpty()) {
            return;
        }
        for (String letterId : delivered) {
            CuriosityEvents.post(CuriosityEvents.MAIL_DELIVERED, town.getTownId(), player, Map.of("letterId", letterId));
        }
        toast(Universe.get().getPlayer(player), delivered.size() == 1 ? "toast.newOne" : "toast.newMany", delivered.size(), town);
    }

    /** A member has joined: say so when letters are waiting unread in any of their towns. */
    static void remindOnJoin(@Nonnull World world, @Nonnull PlayerRef playerRef) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        UUID player = playerRef.getUuid();
        if (plugin == null || player == null || !AetherhavenFeatures.isLoaded(AetherhavenPluginIds.MAIL)) {
            return;
        }
        TownManager manager = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        for (TownRecord town : manager.findAllTownsForPlayerInWorld(player)) {
            TownMail mail = town.peekMail();
            TownMail.Box box = mail == null ? null : mail.peekBox(player.toString());
            // Only letters the page can still show: one whose pack was removed can never be read.
            int unread = box == null ? 0 : (int) box.letters().stream()
                .filter(entry -> !entry.isRead() && MailCatalog.get().byId(entry.letterId()) != null)
                .count();
            if (unread > 0) {
                toast(playerRef, unread == 1 ? "toast.waitingOne" : "toast.waitingMany", unread, town);
            }
        }
    }

    private static void toast(@Nullable PlayerRef playerRef, @Nonnull String key, int count, @Nonnull TownRecord town) {
        if (playerRef == null) {
            return;
        }
        String name = town.getDisplayName();
        NotificationUtil.sendNotification(
            playerRef.getPacketHandler(),
            Message.translation(LANG + key).param("count", String.valueOf(count)).param("town", name == null ? "" : name),
            NotificationStyle.Default
        );
    }
}
