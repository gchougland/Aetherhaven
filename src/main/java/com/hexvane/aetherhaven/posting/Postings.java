package com.hexvane.aetherhaven.posting;

import com.hexvane.aetherhaven.town.ResidentNpcRecord;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkCharacterBinding;
import com.hexvane.aetherhaven.villager.TownVillagerBinding;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3dc;

/**
 * The one question every system that moves, respawns or removes an NPC asks first: where is this NPC supposed to be?
 *
 * <p>Every method here is a read of {@link PostingLedger}'s immutable index, safe from any thread, and returns the
 * old behaviour ("in town, go ahead") at once when no posting exists anywhere on the server.
 *
 * <p>Keys: {@code townsfolk:<characterId>}, {@code villager:<role>}, {@code guard:<characterId>}. A key is unique
 * within a town, not within a world, so systems that know their town use the forms that take a town id.
 */
public final class Postings {
    public static final String KIND_TOWNSFOLK = "townsfolk";
    public static final String KIND_VILLAGER = "villager";
    public static final String KIND_GUARD = "guard";

    private static final ConcurrentHashMap<String, PostingLedger> LEDGERS = new ConcurrentHashMap<>();
    /** True when any loaded world has any posting. Read before anything else by every guard. */
    private static volatile boolean any;

    private Postings() {}

    // ---- the fixed API ----

    /**
     * Does this NPC belong at {@code place}? With no posting it belongs in town. Exact when at most one town in the
     * world posts the key; see {@link PostingLedger#belongsHere(String, PostingPlace)}.
     */
    public static boolean belongsHere(@Nonnull World world, @Nonnull String npcKey, @Nonnull PostingPlace place) {
        if (!any) {
            return place.isTown();
        }
        PostingLedger ledger = LEDGERS.get(world.getName());
        return ledger == null ? place.isTown() : ledger.belongsHere(npcKey, place);
    }

    /**
     * True when the entity is the canonical copy and is where its posting says, and for anything no posting
     * mentions. False for a superseded copy and for a copy that is mid move.
     */
    public static boolean mayActOn(@Nonnull World world, @Nonnull UUID entityUuid) {
        if (!any) {
            return true;
        }
        PostingLedger ledger = LEDGERS.get(world.getName());
        return ledger == null || ledger.mayActOn(entityUuid);
    }

    /** A detached copy of the NPC's posting, or null when it has none (it is then in town as a resident). */
    @Nullable
    public static NpcPosting postingOf(@Nonnull World world, @Nonnull String npcKey) {
        if (!any) {
            return null;
        }
        PostingLedger ledger = LEDGERS.get(world.getName());
        if (ledger == null) {
            return null;
        }
        List<PostingLedger.Entry> entries = ledger.entries(npcKey);
        return entries.isEmpty() ? null : entries.get(0).posting();
    }

    // ---- the same questions for callers that know their town or hold the entity ----

    public static boolean belongsHere(
        @Nonnull World world,
        @Nonnull UUID townId,
        @Nonnull String npcKey,
        @Nonnull PostingPlace place
    ) {
        if (!any) {
            return place.isTown();
        }
        PostingLedger ledger = LEDGERS.get(world.getName());
        return ledger == null ? place.isTown() : ledger.belongsHere(townId, npcKey, place);
    }

    /** True when the town's own systems may spawn, revive or reconcile this NPC: no posting, or settled in town. */
    public static boolean inTown(@Nonnull World world, @Nonnull UUID townId, @Nonnull String npcKey) {
        return belongsHere(world, townId, npcKey, PostingPlace.TOWN);
    }

    /** True when this character of this town is in town both as a townsfolk and as a guard (it is one or the other). */
    public static boolean characterInTown(@Nonnull World world, @Nonnull UUID townId, @Nonnull String characterId) {
        if (!any) {
            return true;
        }
        return inTown(world, townId, townsfolkKey(characterId)) && inTown(world, townId, guardKey(characterId));
    }

    /** True when a posting names this entity as its canonical copy. Such an entity is never a duplicate to purge. */
    public static boolean isCanonical(@Nonnull World world, @Nonnull UUID entityUuid) {
        if (!any) {
            return false;
        }
        PostingLedger ledger = LEDGERS.get(world.getName());
        return ledger != null && ledger.entryForCanonical(entityUuid) != null;
    }

    /** {@link #inTown(World, UUID, String)} for a saved resident row. */
    public static boolean inTown(@Nonnull World world, @Nonnull TownRecord town, @Nonnull ResidentNpcRecord record) {
        if (!any) {
            return true;
        }
        String key = keyOf(record);
        return key == null || town.getTownId() == null || inTown(world, town.getTownId(), key);
    }

    @Nullable
    public static NpcPosting postingOf(@Nonnull World world, @Nonnull UUID townId, @Nonnull String npcKey) {
        if (!any) {
            return null;
        }
        PostingLedger ledger = LEDGERS.get(world.getName());
        PostingLedger.Entry e = ledger == null ? null : ledger.entry(townId, npcKey);
        return e == null ? null : e.posting();
    }

    /** May one of the town's own systems act on this entity? See {@link PostingLedger#townMayActOn(UUID)}. */
    public static boolean townMayActOn(@Nonnull World world, @Nonnull UUID entityUuid) {
        if (!any) {
            return true;
        }
        PostingLedger ledger = LEDGERS.get(world.getName());
        return ledger == null || ledger.townMayActOn(entityUuid);
    }

    /** {@link #townMayActOn(World, UUID)} for an entity a tick system holds. Reads only that entity's own UUID. */
    public static boolean townMayActOn(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        if (!any) {
            return true;
        }
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        return uc == null || townMayActOn(store.getExternalData().getWorld(), uc.getUuid());
    }

    /** {@link #mayActOn(World, UUID)} for an entity a tick system holds. */
    public static boolean mayActOn(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        if (!any) {
            return true;
        }
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        return uc == null || mayActOn(store.getExternalData().getWorld(), uc.getUuid());
    }

    /** May this entity be teleported to {@code target}? See {@link PostingLedger#mayTeleportTo}. */
    public static boolean mayTeleportTo(
        @Nonnull Store<EntityStore> store,
        @Nonnull Ref<EntityStore> ref,
        @Nonnull Vector3dc target
    ) {
        if (!any) {
            return true;
        }
        UUIDComponent uc = store.getComponent(ref, UUIDComponent.getComponentType());
        if (uc == null) {
            return true;
        }
        PostingLedger ledger = LEDGERS.get(store.getExternalData().getWorld().getName());
        return ledger == null || ledger.mayTeleportTo(uc.getUuid(), target.x(), target.z());
    }

    // ---- keys ----

    @Nonnull
    public static String townsfolkKey(@Nonnull String characterId) {
        return KIND_TOWNSFOLK + ":" + characterId.trim();
    }

    @Nonnull
    public static String villagerKey(@Nonnull String roleId) {
        return KIND_VILLAGER + ":" + roleId.trim();
    }

    @Nonnull
    public static String guardKey(@Nonnull String characterId) {
        return KIND_GUARD + ":" + characterId.trim();
    }

    /** Keys compare without regard to case or outer spaces. */
    @Nonnull
    public static String normalizeKey(@Nonnull String npcKey) {
        return npcKey.trim().toLowerCase(Locale.ROOT);
    }

    /** {@code townsfolk}, {@code villager} or {@code guard}; null when the key is not one of ours. */
    @Nullable
    public static String kindOf(@Nonnull String npcKey) {
        int sep = npcKey.indexOf(':');
        if (sep <= 0) {
            return null;
        }
        String kind = npcKey.substring(0, sep).trim().toLowerCase(Locale.ROOT);
        return switch (kind) {
            case KIND_TOWNSFOLK, KIND_VILLAGER, KIND_GUARD -> kind;
            default -> null;
        };
    }

    /** The character id or role id part of a key; empty when there is none. */
    @Nonnull
    public static String idOf(@Nonnull String npcKey) {
        int sep = npcKey.indexOf(':');
        return sep < 0 ? "" : npcKey.substring(sep + 1).trim();
    }

    /** The key of a saved resident row, or null when the row names nobody. */
    @Nullable
    public static String keyOf(@Nonnull ResidentNpcRecord record) {
        TownsfolkCharacterBinding identity = record.getTownsfolkIdentity();
        if (identity != null && !identity.getCharacterId().isBlank()) {
            return TownVillagerBinding.KIND_GUARD.equals(record.getKind())
                ? guardKey(identity.getCharacterId())
                : townsfolkKey(identity.getCharacterId());
        }
        String role = record.getNpcRoleId();
        return role == null || role.isBlank() ? null : villagerKey(role);
    }

    /** The key of a live entity from its components, or null when it is not a townsfolk, villager or guard. */
    @Nullable
    public static String keyOf(
        @Nullable TownVillagerBinding binding,
        @Nullable TownsfolkCharacterBinding identity,
        @Nullable String roleName
    ) {
        if (binding == null) {
            return null;
        }
        if (identity != null && !identity.getCharacterId().isBlank()) {
            return TownVillagerBinding.KIND_GUARD.equals(binding.getKind())
                ? guardKey(identity.getCharacterId())
                : townsfolkKey(identity.getCharacterId());
        }
        return roleName == null || roleName.isBlank() ? null : villagerKey(roleName);
    }

    // ---- ledgers ----

    /** True when any loaded world has any posting. */
    public static boolean any() {
        return any;
    }

    /** The world's ledger, made empty if it does not exist yet. */
    @Nonnull
    public static PostingLedger ledger(@Nonnull String worldName) {
        return LEDGERS.computeIfAbsent(worldName, n -> new PostingLedger());
    }

    @Nullable
    public static PostingLedger ledgerIfPresent(@Nonnull String worldName) {
        return LEDGERS.get(worldName);
    }

    /** Rebuilds a world's index from its towns. World thread only; call after every change to any posting. */
    public static void rebuild(@Nonnull String worldName, @Nonnull Collection<TownRecord> towns) {
        ledger(worldName).rebuild(towns);
        refreshAny();
    }

    public static void unloadWorld(@Nonnull String worldName) {
        LEDGERS.remove(worldName);
        refreshAny();
    }

    private static void refreshAny() {
        boolean found = false;
        for (PostingLedger ledger : LEDGERS.values()) {
            if (!ledger.isEmpty()) {
                found = true;
                break;
            }
        }
        any = found;
    }
}
