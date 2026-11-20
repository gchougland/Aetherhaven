package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The glint (DESIGN 5.4 and the wave-3 order): a slow maroon-and-white star over a mount, from two sources, both in
 * memory only, nothing saved, nothing polled per player outside the one two-second room task that runs only while the
 * interior is awake.
 * <ul>
 * <li><b>Newly placed</b> (DESIGN 5.4): every seat filled since the interior last woke glints for everyone inside,
 *     until the interior sleeps or the piece is taken back. A Prep Desk placing thus leaves a trail to walk.</li>
 * <li><b>Carried</b> (the wave-3 order, "the glint on a mount whose exhibit the holder carries"): for each visitor, the
 *     empty seat of the piece in that visitor's HAND glints for that visitor alone (a mount takes its piece from the
 *     hand only, so the hand is what tells where to go).</li>
 * </ul>
 * OWNER: m2-extras (Wave 3). Callers: m2-mounts ({@link #mark} after every placing); the room task calls {@link Emitter};
 * {@link MuseumTakeBack} calls {@link #forget}.
 */
public final class MuseumGlint {
    /** The particle system of m2-sense (fullbright star, about a third of a block). */
    public static final String PARTICLE = "Aetherhaven_Museum_Glint";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Map<UUID, Set<String>> MARKS = new ConcurrentHashMap<>();
    /** For the checks: glints sent for newly placed seats and for carried pieces since the server started. */
    private static final AtomicLong PLACED_SENT = new AtomicLong();
    private static final AtomicLong CARRIED_SENT = new AtomicLong();

    private MuseumGlint() {}

    /** A seat ({@code wing:itemId}) was filled just now in this town's interior. Any thread. */
    public static void mark(@Nonnull UUID townId, @Nonnull String seatKey) {
        MARKS.computeIfAbsent(townId, ignored -> ConcurrentHashMap.newKeySet()).add(seatKey);
    }

    /** The seats filled since the interior last woke. Never null. */
    @Nonnull
    public static Set<String> marked(@Nonnull UUID townId) {
        Set<String> marks = MARKS.get(townId);
        return marks == null ? Set.of() : Set.copyOf(marks);
    }

    /** A seat was emptied (take-back): it stops glinting. Any thread. */
    static void forget(@Nonnull UUID townId, @Nonnull String seatKey) {
        Set<String> marks = MARKS.get(townId);
        if (marks != null) {
            marks.remove(seatKey);
        }
    }

    /** For the checks: {placed glints sent, carried glints sent}. */
    static long[] sent() {
        return new long[] {PLACED_SENT.get(), CARRIED_SENT.get()};
    }

    /** The item in the player's hand (active hotbar slot), or null. World thread. */
    @Nullable
    static String heldItemId(@Nonnull Ref<EntityStore> ref) {
        Store<EntityStore> store = ref.getStore();
        InventoryComponent.Hotbar hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null) {
            return null;
        }
        byte slot = hotbar.getActiveSlot();
        if (slot < 0 || slot >= hotbar.getInventory().getCapacity()) {
            return null;
        }
        ItemStack stack = hotbar.getInventory().getItemStack(slot);
        return ItemStack.isEmpty(stack) ? null : stack.getItemId();
    }

    /**
     * The empty seat a held item belongs on (the exhibit itself or one of its aliases), or null when it is on show, has
     * no seat in this plan, or is no exhibit.
     */
    @Nullable
    static MuseumSeat seatForHeld(@Nonnull MuseumPlanGenerator.Plan plan, @Nullable TownMuseum museum, @Nullable String held) {
        if (held == null || plan.isEmpty()) {
            return null;
        }
        for (MuseumWing wing : MuseumCatalog.current().wings()) {
            MuseumWing.Exhibit exhibit = wing.exhibitTaking(held);
            if (exhibit == null) {
                continue;
            }
            if (MuseumPolicy.shown(museum, wing, exhibit.itemId())) {
                return null;
            }
            MuseumSeat seat = plan.seatFor(wing.id(), exhibit.itemId());
            if (seat != null) {
                return seat;
            }
        }
        return null;
    }

    /** Where a seat's glint stands: just over the exhibit's point. */
    @Nonnull
    private static Vector3d point(@Nonnull MuseumSeat seat) {
        return new Vector3d(seat.x(), seat.y() + 0.35, seat.z());
    }

    /** The room task's listener: emits the glint on every tick and forgets a town's marks when its interior sleeps. */
    public static final class Emitter implements MuseumRoomTask.Listener {
        @Override
        public void tick(@Nonnull World interior, @Nonnull UUID townId) {
            List<Ref<EntityStore>> viewers = new ArrayList<>();
            for (PlayerRef playerRef : interior.getPlayerRefs()) {
                Ref<EntityStore> ref = playerRef.getReference();
                if (ref != null && ref.isValid()) {
                    viewers.add(ref);
                }
            }
            if (viewers.isEmpty()) {
                return;
            }
            MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
            if (plan.isEmpty()) {
                return;
            }
            // The record lives on the home thread; it is only read here with map gets, as the HUD line does.
            TownRecord town = MuseumScreenUse.town(townId);
            TownMuseum museum = town == null ? null : town.peekMuseum();
            Store<EntityStore> store = interior.getEntityStore().getStore();
            try {
                Set<String> marks = MARKS.get(townId);
                if (marks != null) {
                    for (String key : List.copyOf(marks)) {
                        int colon = key.indexOf(':');
                        MuseumSeat seat = colon <= 0 ? null : plan.seatFor(key.substring(0, colon), key.substring(colon + 1));
                        if (seat == null || museum == null || museum.donation(seat.wingId(), seat.itemId()) == null) {
                            marks.remove(key);
                            continue;
                        }
                        ParticleUtil.spawnParticleEffect(PARTICLE, point(seat), viewers, store);
                        PLACED_SENT.incrementAndGet();
                    }
                }
                for (Ref<EntityStore> viewer : viewers) {
                    MuseumSeat seat = seatForHeld(plan, museum, heldItemId(viewer));
                    if (seat != null) {
                        ParticleUtil.spawnParticleEffect(PARTICLE, point(seat), List.of(viewer), store);
                        CARRIED_SENT.incrementAndGet();
                    }
                }
            } catch (RuntimeException e) {
                LOG.atFine().withCause(e).log("Museum glint: %s could not be sent in %s", PARTICLE, interior.getName());
            }
        }

        @Override
        public void asleep(@Nonnull UUID townId) {
            MARKS.remove(townId);
        }
    }

    /** Called once from MuseumBootstrap.register. Nothing to register: the room task calls the emitter. */
    static void register(@Nonnull AetherhavenPlugin core, @Nonnull JavaPlugin host) {}
}
