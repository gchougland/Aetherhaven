package com.hexvane.aetherhaven.plugin;

import com.hypixel.hytale.logger.HytaleLogger;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A small notice board between the 5.0 feature packs, so one can react to another without importing it: the Museum
 * says a wing was completed, and Mail may answer with a letter.
 *
 * <p>Post from the world thread, after your own town state is updated. A listener runs at once on the poster's
 * thread: it may change town records and message players, and must never write to the entity store.
 */
public final class CuriosityEvents {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    /** An exhibit was donated. Data: wingId, itemId, donated (exhibits now shown in that wing), total (exhibits in the wing). */
    public static final String MUSEUM_DONATED = "museum.donated";
    /** The last exhibit of a wing was donated. Data: wingId. */
    public static final String MUSEUM_WING_COMPLETED = "museum.wingCompleted";
    /** A sticky museum set piece reached a higher stage (the Count steps are the set piece core_count). Data: setPiece, stage. */
    public static final String MUSEUM_COUNT_STEP = "museum.countStep";
    /** Every exhibit of a set (a bay, a people, a tank) is on show for the first time. Data: wingId, setId. */
    public static final String MUSEUM_SET_COMPLETED = "museum.setCompleted";
    /** A dig spot was dug up. Data: itemId, rarity. */
    public static final String ARCHAEOLOGY_UNEARTHED = "archaeology.unearthed";
    /** A critter was caught. Data: itemId, critter (the creature's role id). */
    public static final String CRITTER_CAUGHT = "critters.caught";
    /** A strongbox was opened. Data: tier, clean (true when no pick broke). */
    public static final String STRONGBOX_OPENED = "lockpick.opened";
    /** A letter reached a mailbox. Data: letterId. */
    public static final String MAIL_DELIVERED = "mail.delivered";
    /** A lot was bought. Data: lotId, price. */
    public static final String LOT_SOLD = "lots.sold";
    /** A lot was rented. Data: lotId, rent. */
    public static final String LOT_RENTED = "lots.rented";
    /** A bridge was finished. Data: length. */
    public static final String BRIDGE_BUILT = "bridge.built";
    /** A daily request on the notice board was fulfilled. Data: villager (role id), itemId. */
    public static final String NOTICE_REQUEST_DONE = "noticeboard.requestDone";
    /** A town project was completed. Data: projectId. */
    public static final String TOWN_PROJECT_COMPLETED = "projects.completed";
    /** A horse was bought at the stables. Data: horse (the horse offer id). */
    public static final String HORSE_BOUGHT = "stables.horseBought";
    /** A festival trophy was awarded. Data: festivalId, itemId. */
    public static final String TROPHY_AWARDED = "trophies.awarded";
    /** Subscribe with this type to hear everything. */
    public static final String ANY = "*";

    /** One thing that happened. {@code townId} and {@code playerUuid} are null when there is none. */
    public record Event(
        @Nonnull String type, @Nullable UUID townId, @Nullable UUID playerUuid, @Nonnull Map<String, String> data
    ) {
        @Nonnull
        public String get(@Nonnull String key) {
            String value = data.get(key);
            return value == null ? "" : value;
        }
    }

    private static final Map<String, List<Consumer<Event>>> LISTENERS = new ConcurrentHashMap<>();

    private CuriosityEvents() {}

    public static void subscribe(@Nonnull String type, @Nonnull Consumer<Event> listener) {
        LISTENERS.computeIfAbsent(type, ignored -> new CopyOnWriteArrayList<>()).add(listener);
    }

    public static void post(
        @Nonnull String type, @Nullable UUID townId, @Nullable UUID playerUuid, @Nonnull Map<String, String> data
    ) {
        Event event = new Event(type, townId, playerUuid, Map.copyOf(data));
        deliver(LISTENERS.get(type), event);
        deliver(LISTENERS.get(ANY), event);
    }

    /** Forgets every listener. Called before the feature packs register, so a plugin reload starts clean. */
    public static void clear() {
        LISTENERS.clear();
    }

    private static void deliver(@Nullable List<Consumer<Event>> listeners, @Nonnull Event event) {
        if (listeners == null) {
            return;
        }
        for (Consumer<Event> listener : listeners) {
            try {
                listener.accept(event);
            } catch (RuntimeException e) {
                LOGGER.atWarning().withCause(e).log("A listener failed on %s", event.type());
            }
        }
    }
}
