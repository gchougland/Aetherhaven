package com.hexvane.aetherhaven.post;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.ui.UiSoundEffects;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The mailbox in the world shows its owner's post (design B.2): the red flag goes up for an unread letter, from a player
 * or a villager, and a parcel sits on the shelf while goods wait to be taken (a player parcel or a villager gift). A
 * mailbox with no owner follows the same rule for anyone in its town ({@link #stateFor}). The truth lives in the ledger,
 * the post store and the town's villager mail; the block state is only a picture of it.
 *
 * <p>Every 5 seconds, on each world's thread, only mailboxes in loaded chunks within {@link #NEAR} blocks of a player are
 * looked at ({@link Tracker} knows where the loaded ones are), so no chunk is ever loaded for a flag. Pages call
 * {@link #syncNear} right after a send, a read or a claim, so the mailbox in front of the player changes at once.
 */
public final class MailboxFlags {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    static final float INTERVAL_SECONDS = 5f;
    /** Mailboxes farther than this from every player are left as they are. */
    static final int NEAR = 64;
    /** The flag creaking up. */
    static final String SOUND_FLAG = "Aetherhaven_Post_Mailbox_Flag";

    /** Loaded mailboxes per world name, as packed positions. */
    private static final Map<String, Set<Long>> LOADED = new ConcurrentHashMap<>();
    /** Whether player mail is switched on ({@code PlayerMailEnabled}); off, only villager letters move the flag. */
    @Nonnull
    private static volatile BooleanSupplier enabled = () -> true;

    private MailboxFlags() {}

    /** Called from the mail feature's setup: the component, the systems and the switch. */
    public static void register(@Nonnull AetherhavenPlugin plugin, @Nonnull BooleanSupplier playerMailEnabled) {
        enabled = playerMailEnabled;
        MailboxOwner.register(plugin.getChunkStoreRegistry());
        plugin.getChunkStoreRegistry().registerSystem(new Tracker());
        plugin.getEntityStoreRegistry().registerSystem(new Tick());
        plugin.getEntityStoreRegistry().registerSystem(new Place());
    }

    /**
     * What waits for one player (or, combined with {@link #or}, for anyone in a town): unread player letters, player
     * parcels to take, unread villager letters, and villager letters whose gifts are not taken yet.
     */
    public record Waiting(boolean unreadLetter, boolean parcel, boolean unreadVillager, boolean villagerGift) {
        public static final Waiting NONE = new Waiting(false, false, false, false);

        @Nonnull
        public Waiting or(@Nonnull Waiting other) {
            return new Waiting(unreadLetter || other.unreadLetter, parcel || other.parcel,
                unreadVillager || other.unreadVillager, villagerGift || other.villagerGift);
        }

        public boolean any() {
            return unreadLetter || parcel || unreadVillager || villagerGift;
        }
    }

    /** The villager letters a player has waiting, for a mailbox at x, z. Supplied by the villager mail feature. */
    @FunctionalInterface
    public interface VillagerPost {
        @Nonnull
        Waiting waiting(@Nonnull World world, int x, int z, @Nonnull UUID player);
    }

    @Nonnull
    private static volatile VillagerPost villagers = (world, x, z, player) -> Waiting.NONE;

    /** Called from the villager mail feature's setup, so villager letters raise the flag too. */
    public static void setVillagerPost(@Nonnull VillagerPost source) {
        villagers = source;
    }

    /**
     * The flag rule: Parcel while anything can be taken (a player parcel or a villager gift), else Mail while any letter
     * is unread, else the plain mailbox with its flag down.
     */
    @Nonnull
    public static String stateFor(@Nonnull Waiting w) {
        if (w.parcel() || w.villagerGift()) {
            return MailboxOwner.STATE_PARCEL;
        }
        if (w.unreadLetter() || w.unreadVillager()) {
            return MailboxOwner.STATE_MAIL;
        }
        return StateData.NULL_STATE_ID;
    }

    /** Everything waiting for one player at the mailbox at x, z. Player post counts only while player mail is on. */
    @Nonnull
    public static Waiting waitingFor(@Nonnull World world, int x, int z, @Nonnull UUID player, @Nullable PostService post, boolean on) {
        Waiting mine = on && post != null
            ? new Waiting(post.hasUnread(player), post.parcelFor(player), false, false) : Waiting.NONE;
        Waiting villager;
        try {
            villager = villagers.waiting(world, x, z, player);
        } catch (RuntimeException e) {
            LOG.atWarning().withCause(e).log("Post: villager letters for %s could not be read", player);
            villager = Waiting.NONE;
        }
        return mine.or(new Waiting(false, false, villager.unreadVillager(), villager.villagerGift()));
    }

    /** What waits at a mailbox: its owner's post, or for a shared one, anyone's in its town. */
    @Nonnull
    public static Waiting waitingAt(@Nonnull World world, int x, int z, @Nullable UUID owner, @Nonnull List<UUID> townMembers,
        @Nullable PostService post, boolean on) {
        if (owner != null) {
            return waitingFor(world, x, z, owner, post, on);
        }
        Waiting all = Waiting.NONE;
        for (UUID member : townMembers) {
            all = all.or(waitingFor(world, x, z, member, post, on));
        }
        return all;
    }

    /** True when someone in the town of a shared mailbox has post waiting (the page's "someone has post" line). */
    public static boolean someoneHasPost(@Nonnull World world, int x, int z, @Nonnull List<UUID> townMembers, @Nullable PostService post, boolean on) {
        return waitingAt(world, x, z, null, townMembers, post, on).any();
    }

    /** Owner and members of the town whose claim holds this block, or an empty list. */
    @Nonnull
    public static List<UUID> townMembersAt(@Nonnull World world, int x, int z) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        List<UUID> out = new ArrayList<>();
        if (plugin == null) {
            return out;
        }
        TownRecord town = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).findTownContainingBlock(world.getName(), x, z);
        if (town == null) {
            return out;
        }
        if (town.getOwnerUuid() != null) {
            out.add(town.getOwnerUuid());
        }
        for (String raw : town.getMemberRolesRaw().keySet()) {
            try {
                UUID id = UUID.fromString(raw);
                if (!out.contains(id)) {
                    out.add(id);
                }
            } catch (IllegalArgumentException ignored) {
                // A damaged id is skipped.
            }
        }
        return out;
    }

    /** Puts every loaded mailbox near a player of this world right. World thread. */
    public static void syncNear(@Nonnull World world) {
        Set<Long> here = LOADED.get(world.getName());
        if (here == null || here.isEmpty()) {
            return;
        }
        List<int[]> players = new ArrayList<>();
        for (PlayerRef p : world.getPlayerRefs()) {
            Transform t = p.getTransform();
            if (t != null && t.getPosition() != null) {
                players.add(new int[] {(int) Math.floor(t.getPosition().x), (int) Math.floor(t.getPosition().z)});
            }
        }
        if (players.isEmpty()) {
            return;
        }
        PostService post = PostService.live();
        boolean on = enabled.getAsBoolean();
        for (long packed : List.copyOf(here)) {
            int x = unpackX(packed);
            int y = unpackY(packed);
            int z = unpackZ(packed);
            boolean near = false;
            for (int[] p : players) {
                if (Math.abs(p[0] - x) <= NEAR && Math.abs(p[1] - z) <= NEAR) {
                    near = true;
                    break;
                }
            }
            if (near) {
                try {
                    sync(world, x, y, z, post, on);
                } catch (RuntimeException e) {
                    LOG.atWarning().withCause(e).log("Post: mailbox at %s %s %s could not be switched", x, y, z);
                }
            }
        }
    }

    /** {@link #syncNear} as a later task on the world's thread: safe from a tick, a listener or another thread. */
    public static void syncNearSoon(@Nullable World world) {
        if (world == null || !world.isAlive()) {
            return;
        }
        try {
            world.execute(() -> syncNear(world));
        } catch (RuntimeException refused) {
            LOG.atInfo().log("Post: world %s refused a flag update", world.getName());
        }
    }

    /** Switches one mailbox to what its owner's post says. Returns the state it now shows, or null. World thread. */
    @Nullable
    public static String sync(@Nonnull World world, int x, int y, int z, @Nullable PostService post, boolean on) {
        if (ChunkSectionBlockUtil.worldChunkIfInMemory(world, x, z) == null) {
            return null;
        }
        BlockType current = ChunkSectionBlockUtil.blockType(world, x, y, z);
        if (!MailboxOwner.isMailbox(current)) {
            return null;
        }
        MailboxOwner component = MailboxOwner.at(world, x, y, z);
        UUID owner = component == null ? null : component.owner();
        List<UUID> members = owner == null ? townMembersAt(world, x, z) : List.of();
        String wanted = stateFor(waitingAt(world, x, z, owner, members, post, on));
        BlockType target = current.getBlockForState(wanted);
        if (target == null) {
            return null;
        }
        if (target.getId().equals(current.getId())) {
            return wanted;
        }
        Ref<ChunkStore> sectionRef = ChunkSectionBlockUtil.sectionRefAt(world, x, y, z);
        if (sectionRef == null) {
            return null;
        }
        BlockOperations.setBlockInteractionState(world.getChunkStore(), sectionRef, x, y, z, current, wanted, false);
        if (MailboxOwner.STATE_MAIL.equals(wanted)) UiSoundEffects.play3d(world.getEntityStore().getStore(), SOUND_FLAG, x + 0.5, y + 0.8, z + 0.5);
        // The block keeps its block entity across a state change; should a build not, the owner is written back.
        MailboxOwner after = MailboxOwner.at(world, x, y, z);
        if (owner != null && (after == null || !owner.equals(after.owner()))) {
            LOG.atInfo().log("Post: mailbox at %s %s %s lost its owner on a state change; written back", x, y, z);
            MailboxOwner.set(world, x, y, z, owner);
        }
        return wanted;
    }

    // ------------------------------------------------------------------------------------------------- packed positions

    static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    static int unpackX(long p) {
        return (int) (p >> 38);
    }

    static int unpackZ(long p) {
        return (int) ((p << 26) >> 38);
    }

    static int unpackY(long p) {
        return (int) ((p << 52) >> 52);
    }

    // ---------------------------------------------------------------------------------------------------------- systems

    /** Knows which mailboxes are loaded: each block entity carrying {@link MailboxOwner}, added and removed. */
    static final class Tracker extends RefSystem<ChunkStore> {
        @Nonnull
        @Override
        public Query<ChunkStore> getQuery() {
            return Query.and(MailboxOwner.getComponentType(), BlockModule.BlockStateInfo.getComponentType());
        }

        @Override
        public void onEntityAdded(
            @Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
            @Nonnull CommandBuffer<ChunkStore> commandBuffer
        ) {
            World world = store.getExternalData().getWorld();
            BlockModule.BlockStateInfo info = store.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
            Vector3i pos = new Vector3i();
            if (world != null && info != null && info.fillWorldPos(store, pos)) {
                LOADED.computeIfAbsent(world.getName(), k -> ConcurrentHashMap.newKeySet()).add(pack(pos.x, pos.y, pos.z));
            }
        }

        @Override
        public void onEntityRemove(
            @Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
            @Nonnull CommandBuffer<ChunkStore> commandBuffer
        ) {
            World world = store.getExternalData().getWorld();
            BlockModule.BlockStateInfo info = commandBuffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
            Vector3i pos = new Vector3i();
            if (world != null && info != null && info.fillWorldPos(store, pos)) {
                Set<Long> here = LOADED.get(world.getName());
                if (here != null) {
                    here.remove(pack(pos.x, pos.y, pos.z));
                }
            }
        }
    }

    /** Every {@link #INTERVAL_SECONDS}, per world, asks that world's thread to put the nearby mailboxes right. */
    static final class Tick extends TickingSystem<EntityStore> {
        private final Map<String, float[]> timers = new ConcurrentHashMap<>();

        @Override
        public void tick(float dt, int systemIndex, @Nonnull Store<EntityStore> store) {
            World world = store.getExternalData().getWorld();
            if (world == null || !world.isAlive()) {
                return;
            }
            float[] timer = timers.computeIfAbsent(world.getName(), k -> new float[1]);
            timer[0] += dt;
            if (timer[0] < INTERVAL_SECONDS) {
                return;
            }
            timer[0] = 0f;
            Set<Long> here = LOADED.get(world.getName());
            if (here != null && !here.isEmpty()) {
                // Block changes are made outside the tick.
                world.execute(() -> syncNear(world));
            }
        }
    }

    /** A mailbox belongs to the member who placed it: the placer is written into the new block. */
    static final class Place extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Place() {
            super(PlaceBlockEvent.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Query.and(Player.getComponentType(), UUIDComponent.getComponentType());
        }

        @Override
        public void handle(
            int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull PlaceBlockEvent event
        ) {
            if (event.isCancelled()) {
                return;
            }
            ItemStack hand = event.getItemInHand();
            if (hand == null || hand.isEmpty() || !MailboxOwner.MAILBOX_ID.equals(hand.getItemId())) {
                return;
            }
            UUIDComponent id = store.getComponent(chunk.getReferenceTo(index), UUIDComponent.getComponentType());
            if (id == null || id.getUuid() == null) {
                return;
            }
            UUID placer = id.getUuid();
            World world = store.getExternalData().getWorld();
            Vector3i pos = new Vector3i(event.getTargetBlock());
            // The block exists once the placement has run; the owner is written after it, on the world thread.
            world.execute(() -> {
                if (MailboxOwner.set(world, pos.x, pos.y, pos.z, placer)) {
                    LOG.atInfo().log("Post: mailbox at %s %s %s belongs to %s", pos.x, pos.y, pos.z, placer);
                    sync(world, pos.x, pos.y, pos.z, PostService.live(), enabled.getAsBoolean());
                }
            });
        }
    }
}
