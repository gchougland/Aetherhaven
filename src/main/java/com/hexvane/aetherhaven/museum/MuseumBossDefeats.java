package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.spatial.SpatialResource;
import org.joml.Vector3d;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.Role;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The bosses a town's members have helped defeat, for set pieces with {@code "when": {"bossDefeated": "<id>"}} or a list of ids, any one of them (the
 * Chapter 1 room's Gobliterator statue).
 *
 * <p>A boss is named by its memory id, the one the base game's Memories use: the role's {@code MemoriesNameOverride},
 * else its role name. Its role name is recorded too when it differs, for a boss whose memory id it shares with lesser
 * NPCs. Credit follows the base game's own kill memory ({@code NPCMemory.KillMemoriesSystem}): every
 * player within the role's {@code MemoriesKillRange} (150 blocks when it sets none) when the boss dies, whoever struck
 * the last blow. The Gobliterator's last phase dies by a scripted arena death, so a killer is often not known at all.
 * Only the ids some loaded set piece asks for are recorded ({@link #tracked}).
 *
 * <p>The fight happens in an instance, so every town of each credited player is found across the loaded worlds and
 * written on its own world's thread. A town whose world is not loaded then is missed.
 */
public final class MuseumBossDefeats {
    /** The base game's default kill range for memories, used when a boss role sets none. */
    static final double DEFAULT_RANGE = 150.0;

    private MuseumBossDefeats() {}

    /** Whether some loaded set piece asks for this boss. */
    static boolean tracked(@Nonnull String bossId, @Nonnull Iterable<MuseumSetPiece> pieces) {
        for (MuseumSetPiece piece : pieces) {
            if (piece.when() != null && MuseumSetPiece.bossIds(piece.when().bossDefeated()).contains(bossId)) {
                return true;
            }
        }
        return false;
    }

    /** The memory id the base game gives a role: its override when set, else the role name. */
    @Nonnull
    static String memoryId(@Nullable String override, @Nonnull String roleName) {
        return override != null && !override.isEmpty() ? override : roleName;
    }

    /** Records a defeat on one town. Home world thread of the town. Returns true when it is new. */
    static boolean record(@Nonnull TownRecord town, @Nonnull String bossId) {
        return town.getMuseum().markBossDefeated(bossId);
    }

    /** Hears every NPC death; a tracked boss credits the towns of the players near it. */
    public static final class Deaths extends DeathSystems.OnDeathSystem {
        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
        }

        @Override
        public void onComponentAdded(
            @Nonnull Ref<EntityStore> ref,
            @Nonnull DeathComponent death,
            @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> buffer
        ) {
            NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
            Role role = npc == null ? null : npc.getRole();
            if (role == null || npc.getRoleName() == null) {
                return;
            }
            // The memory id, and the role name too when it differs: a role whose template shares its memory with
            // lesser NPCs (Dungeon Bosses' Cinder_Spawn remembers as Spawn_Void, like every Void Spawn) can then be
            // named exactly.
            List<String> bossIds = new ArrayList<>();
            for (String id : List.of(memoryId(role.getMemoriesNameOverride(), npc.getRoleName()), npc.getRoleName())) {
                if (!bossIds.contains(id) && tracked(id, MuseumFixtures.setPieces())) {
                    bossIds.add(id);
                }
            }
            if (bossIds.isEmpty()) {
                return;
            }
            TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                return;
            }
            Vector3d at = transform.getPosition();
            double range = role.getMemoriesKillRange() > 0 ? role.getMemoriesKillRange() : DEFAULT_RANGE;
            SpatialResource<Ref<EntityStore>, EntityStore> spatial =
                store.getResource(EntityModule.get().getPlayerSpatialResourceType());
            List<Ref<EntityStore>> nearby = SpatialResource.getThreadLocalReferenceList();
            spatial.getSpatialStructure().collect(at, range, nearby);
            List<UUID> players = new ArrayList<>();
            for (Ref<EntityStore> player : new ArrayList<>(nearby)) {
                if (!player.isValid()) {
                    continue;
                }
                UUIDComponent uuid = store.getComponent(player, UUIDComponent.getComponentType());
                if (uuid != null) {
                    players.add(uuid.getUuid());
                }
            }
            for (UUID player : players) {
                for (TownRecord town : AetherhavenWorldRegistries.listTownsForPlayerAcrossWorlds(player)) {
                    for (String bossId : bossIds) {
                        credit(town.getTownId(), town.getWorldName(), bossId);
                    }
                }
            }
        }

        private static void credit(@Nonnull UUID townId, @Nonnull String worldName, @Nonnull String bossId) {
            World home = Universe.get().getWorld(worldName);
            if (home == null) {
                return;
            }
            home.execute(() -> {
                TownManager tm = AetherhavenWorldRegistries.getTownManagerIfLoaded(home);
                TownRecord town = tm == null ? null : tm.getTown(townId);
                if (town != null && record(town, bossId)) {
                    tm.updateTown(town);
                }
            });
        }
    }
}
