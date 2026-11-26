package com.hexvane.aetherhaven.museum;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.command.AetherhavenTestCommand;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hypixel.hytale.builtin.tagset.TagSetPlugin;
import com.hypixel.hytale.builtin.tagset.config.NPCGroup;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.gameplay.GameplayConfig;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * {@code /ah test museumguard} (m2-fix-guard): who may change what inside a town's galleries, read on a real interior
 * of the real plan. Console; no player needed. It proves, in this order:
 * <ol>
 *   <li>the interior's gameplay config is {@code Aetherhaven_Museum}: block placement (the only gate of the engine's
 *   bucket interactions) is off, and breaking, gathering and the way out at death are what the parent gives;</li>
 *   <li>a live world follows a changed config at once: the interior is set back to the older {@code Aetherhaven} (what
 *   an interior made from the older template carries), the world then answers "placement allowed", an open puts it
 *   right again before anyone could be let in;</li>
 *   <li>the vanilla Capture Crate's group no longer takes any museum creature role (the vanilla Rabbit still is);</li>
 *   <li>a creature that is not the museum's own, let out in the hall and in a habitat box, is gone after one reconcile;
 *   the museum's own creatures and the patrons are all still there;</li>
 *   <li>Use stays open on the museum's own blocks and on seats, and is ordinary on lanterns, the chandelier, the
 *   Scarecrow and the Rootstone.</li>
 * </ol>
 */
public final class MuseumGuardCheck extends AbstractAsyncCommand {
    public static final String LINE = "Museum guard check: ";
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String FOREIGN = "Rabbit";

    private MuseumGuardCheck() {
        super("museumguard", "Walk-in Museum: no fluids, no crating, no foreign creatures, no Use of ordinary blocks in the galleries");
        setPermissionGroups("hytale:WorldEditor");
    }

    /** Called once from MuseumBootstrap.register. */
    static void register() {
        AetherhavenTestCommand.addFeatureCheck(new MuseumGuardCheck());
        AetherhavenTestCommand.addFeatureCheck(new Read());
        AetherhavenTestCommand.addFeatureCheck(new DoorHere());
    }

    private static void require(boolean ok, String stage, String cause) {
        if (!ok) {
            throw new IllegalStateException(stage + ": " + cause);
        }
    }

    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        List<String> facts = new ArrayList<>();
        return run(facts).handle((done, error) -> {
            Throwable cause = error;
            while (cause != null && cause.getCause() != null && cause != cause.getCause()) {
                cause = cause.getCause();
            }
            String text = MuseumInteriorService.checkLine(error == null
                ? LINE + "PASS. " + String.join(" ", facts)
                : LINE + "FAIL at " + cause.getMessage() + (facts.isEmpty() ? "" : " (before that: " + String.join(" ", facts) + ")"));
            ctx.sendMessage(Message.raw(text));
            LOG.atInfo().log(text);
            return null;
        });
    }

    private static CompletableFuture<Void> run(List<String> facts) {
        AetherhavenPlugin plugin = AetherhavenPlugin.get();
        World home = Universe.get().getDefaultWorld();
        MuseumPlanGenerator.Plan plan = MuseumPlanGenerator.current();
        UUID townId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        World[] interior = new World[1];
        int[] before = new int[3];
        return CompletableFuture.supplyAsync(() -> {
            require(plugin != null && home != null && !plan.isEmpty(), "setup", "no plugin, default world or plan");
            var tm = AetherhavenWorldRegistries.getOrCreateTownManager(home, plugin);
            TownRecord town = new TownRecord(townId, owner, home.getName(), 6144, 128, 6144, 1, 1, System.currentTimeMillis());
            town.setDisplayName("Museum Guard Fixture");
            TownMuseum museum = town.getMuseum();
            MuseumCatalog catalog = MuseumCatalog.current();
            // Enough pieces for four patrons, every living exhibit among them first (the burrow's rabbit included).
            int goal = (int) Math.ceil(catalog.totalExhibits() * MuseumPatrons.MOST) + 1;
            int written = 0;
            long day = com.hexvane.aetherhaven.reputation.VillagerReputationService.currentGameEpochDay(home.getEntityStore().getStore());
            List<MuseumSeat> ordered = new ArrayList<>();
            for (MuseumHabitat habitat : plan.habitats()) {
                ordered.addAll(habitat.residents());
            }
            ordered.addAll(plan.seats());
            for (MuseumSeat seat : ordered) {
                if (written >= goal || seat.itemId() == null) {
                    continue;
                }
                MuseumWing wing = catalog.wing(seat.wingId());
                if (wing != null && MuseumPolicy.record(museum, wing, seat.itemId(), "GuardCheck", owner.toString(), day + written, null)) {
                    written++;
                }
            }
            tm.putTown(town);
            facts.add("Town " + townId + " with " + written + " of " + catalog.totalExhibits() + " pieces.");
            return town;
        }, home)
            .thenCompose(town -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
            .thenCompose(world -> {
                interior[0] = world;
                return CompletableFuture.supplyAsync(() -> {
                    configFacts(world, facts, "fresh interior");
                    // 2. An interior made from the older template carries the parent's id: set it back, read the world.
                    world.getWorldConfig().setGameplayConfig("Aetherhaven");
                    boolean oldAllows = world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed();
                    require(oldAllows, "older config", "the world under the older id \"Aetherhaven\" does not allow placement; the test means nothing");
                    return null;
                }, world);
            })
            .thenCompose(ignored -> MuseumInteriorService.open(home, townId, new Transform(0.5, 130.0, 0.5)))
            .thenCompose(world -> MuseumPatrons.refresh(world, townId).thenApply(placed -> world))
            .thenCompose(world -> CompletableFuture.supplyAsync(() -> {
                configFacts(world, facts, "after the older id was set back and the interior opened again");
                facts.add("A live world follows a changed id at once: under \"Aetherhaven\" the same world said placement allowed=true.");
                crateFacts(facts);
                useFacts(facts);
                before[0] = roles(world).getOrDefault("museum", 0);
                before[1] = MuseumPatrons.count(world);
                // 4. Two foreign creatures: one in the hall at the arrival cell, one in a habitat box.
                int[] arrival = MuseumInteriorLayout.current().arrival();
                spawnForeign(world, new Vector3d(arrival[0] + 0.5, arrival[1], arrival[2] + 0.5));
                MuseumHabitat pen = null;
                for (MuseumHabitat habitat : plan.habitats()) {
                    if (MuseumHabitat.WALK.equals(habitat.mode()) && !habitat.boxes().isEmpty()) {
                        pen = habitat;
                        break;
                    }
                }
                require(pen != null, "foreign", "no walking habitat in the plan");
                int[] box = pen.boxes().get(0);
                spawnForeign(world, new Vector3d((box[0] + box[3]) / 2.0 + 0.5, box[1] + 0.02, (box[2] + box[5]) / 2.0 + 0.5));
                before[2] = MuseumForeignCreatures.list(world).size();
                require(before[2] == 2, "foreign", before[2] + " foreign creatures in the interior after letting out two");
                facts.add("Let out: a " + FOREIGN + " at the arrival cell in the hall and one in habitat " + pen.roomId() + "/" + pen.id()
                    + "; " + before[0] + " museum creatures and " + before[1] + " patrons stand.");
                return null;
            }, world))
            .thenCompose(ignored -> MuseumInteriorService.reconcile(home, interior[0], townId))
            .thenCompose(result -> MuseumInteriorService.census(home, interior[0], townId).thenApply(census -> {
                require(census.wrong().isEmpty(), "census after the sweep", census.line());
                facts.add("Census after the sweep: " + census.line() + ".");
                return result;
            }))
            .thenCompose(result -> CompletableFuture.supplyAsync(() -> {
                World world = interior[0];
                int foreign = MuseumForeignCreatures.list(world).size();
                int museumNow = roles(world).getOrDefault("museum", 0);
                int patronsNow = MuseumPatrons.count(world);
                require(foreign == 0, "sweep", foreign + " foreign creatures still in the interior after a reconcile (" + result + ")");
                require(museumNow == before[0], "sweep", "museum creatures " + before[0] + " before, " + museumNow + " after");
                require(patronsNow == before[1], "sweep", "patrons " + before[1] + " before, " + patronsNow + " after");
                require(before[1] > 0, "sweep", "no patrons stood, so their survival proves nothing");
                facts.add("After one reconcile (" + result.spawned() + " spawned, " + result.removed() + " removed): 0 foreign creatures, "
                    + museumNow + " museum creatures, " + patronsNow + " patrons.");
                return null;
            }, interior[0]))
            .thenRun(() -> MuseumInteriorService.requireNoShowError(townId));
    }

    /** Interior thread. The config the world answers with, against its parent. */
    private static void configFacts(World world, List<String> facts, String when) {
        String id = world.getWorldConfig().getGameplayConfig();
        GameplayConfig now = world.getGameplayConfig();
        GameplayConfig parent = GameplayConfig.getAssetMap().getAsset("Aetherhaven");
        require(MuseumInteriorService.GAMEPLAY_CONFIG.equals(id), "config " + when, "the interior's gameplay config is " + id);
        require(GameplayConfig.getAssetMap().getAsset(MuseumInteriorService.GAMEPLAY_CONFIG) == now, "config " + when, "the world does not answer with the asset " + id);
        require(parent != null, "config " + when, "no Aetherhaven gameplay config loaded");
        boolean place = now.getWorldConfig().isBlockPlacementAllowed();
        boolean gather = now.getWorldConfig().isBlockGatheringAllowed();
        boolean parentGather = parent.getWorldConfig().isBlockGatheringAllowed();
        BlockType stone = BlockType.getAssetMap().getAsset("Rock_Stone");
        boolean breakNow = stone != null && now.getWorldConfig().isBlockBreakingAllowed(stone);
        boolean breakParent = stone != null && parent.getWorldConfig().isBlockBreakingAllowed(stone);
        String respawn = now.getDeathConfig() == null || now.getDeathConfig().getRespawnController() == null ? "none"
            : now.getDeathConfig().getRespawnController().getClass().getSimpleName();
        String respawnParent = parent.getDeathConfig() == null || parent.getDeathConfig().getRespawnController() == null ? "none"
            : parent.getDeathConfig().getRespawnController().getClass().getSimpleName();
        String loss = now.getDeathConfig() == null ? "none" : String.valueOf(now.getDeathConfig().getItemsLossMode());
        String lossParent = parent.getDeathConfig() == null ? "none" : String.valueOf(parent.getDeathConfig().getItemsLossMode());
        require(!place, "config " + when, "block placement is allowed");
        // m2-play-code (Gibson: nothing breakable or placeable in the museum): breaking is off too, which also stops the
        // Crude Hammer (CycleBlockGroup's only gate) and explosions; gathering stays off as in the parent.
        require(!breakNow && !gather, "config " + when, "gathering " + gather + "/" + parentGather + ", breaking " + breakNow + "/" + breakParent);
        require(respawn.equals(respawnParent) && loss.equals(lossParent), "config " + when, "respawn " + respawn + "/" + respawnParent + ", items lost " + loss + "/" + lossParent);
        // The roots that change a block with no allow flag of their own (the hoe's till, the fertilisers, the farming
        // stage tools) carry the tag the museum config blocks.
        List<String> locked = new ArrayList<>();
        for (String rootId : LOCKED_ROOTS) {
            var root = com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction.getAssetMap().getAsset(rootId);
            require(root != null, "config " + when, "no root interaction " + rootId);
            require(!now.getWorldConfig().isRootInteractionAllowed(root), "config " + when, rootId + " may run inside");
            require(parent.getWorldConfig().isRootInteractionAllowed(root), "config " + when, rootId + " is blocked in town too");
            locked.add(rootId);
        }
        facts.add("Gameplay config of the " + when + ": " + id + ", placement allowed=" + place + " (the parent Aetherhaven: "
            + parent.getWorldConfig().isBlockPlacementAllowed() + "), breaking " + breakNow + " (parent " + breakParent + "), gathering " + gather
            + ", respawn " + respawn + ", items lost at death " + loss + " (both as the parent); roots refused inside and allowed in town "
            + locked + ".");
    }

    /** The block-changing roots with no allow flag that the museum config refuses by tag. */
    static final List<String> LOCKED_ROOTS = List.of("Hoe_Till", "Fertilizer_Use", "Fertilizer_Crystal_Use",
        "Root_ChangeFarmingStage_Decrease", "Root_ChangeFarmingStage_Increase", "Root_ChangeFarmingStage_Set");

    /** Any thread. Which roles the vanilla Capture Crate's group takes. */
    private static void crateFacts(List<String> facts) {
        var lookup = TagSetPlugin.get(NPCGroup.class);
        int group = NPCGroup.getAssetMap().getIndex(com.hexvane.aetherhaven.production.RanchCaptureCompatibility.CAPTURE_GROUP);
        require(lookup != null && group >= 0, "crate", "no Capture_Crate group");
        int vanilla = NPCPlugin.get().getIndex(FOREIGN);
        require(vanilla >= 0 && lookup.tagInSet(group, vanilla), "crate", "the vanilla " + FOREIGN + " is not in the crate group, so the lookup proves nothing");
        int museumRoles = 0;
        List<String> taken = new ArrayList<>();
        for (String role : NPCPlugin.get().getBuilderManager().getNameToIndexMap().keySet()) {
            if (!MuseumForeignCreatures.isMuseumRole(role)) {
                continue;
            }
            museumRoles++;
            int index = NPCPlugin.get().getIndex(role);
            if (index >= 0 && lookup.tagInSet(group, index)) {
                taken.add(role);
            }
        }
        require(museumRoles > 0 && taken.isEmpty(), "crate", museumRoles + " museum roles, the crate takes " + taken);
        facts.add("Capture Crate: takes the vanilla " + FOREIGN + ", takes 0 of " + museumRoles + " museum creature roles (Aetherhaven_Museum_Habitat_Rabbit "
            + (NPCPlugin.get().getIndex("Aetherhaven_Museum_Habitat_Rabbit") >= 0 ? "among them" : "NOT LOADED") + ").");
    }

    /** Any thread. Use on the museum's own blocks and on seats stays open; on lanterns and pages it is ordinary. */
    private static void useFacts(List<String> facts) {
        List<String> free = List.of("Aetherhaven_Museum_Door", "Aetherhaven_Museum_Plinth", "Furniture_Tavern_Chair", "Furniture_Village_Bench");
        List<String> ordinary = List.of("Deco_Lantern", "Deco_Lantern_Ceiling", "Furniture_Tavern_Chandelier", "Aetherhaven_Scarecrow", "Aetherhaven_Rootstone");
        List<String> wrong = new ArrayList<>();
        int seen = 0;
        for (String id : free) {
            BlockType block = BlockType.getAssetMap().getAsset(id);
            if (block == null) {
                continue;
            }
            seen++;
            if (!MuseumInteriorProtection.freeToUse(block)) {
                wrong.add(id + " would be refused");
            }
        }
        for (String id : ordinary) {
            BlockType block = BlockType.getAssetMap().getAsset(id);
            if (block == null) {
                continue;
            }
            seen++;
            if (MuseumInteriorProtection.freeToUse(block)) {
                wrong.add(id + " would stay usable");
            }
        }
        int museumBlocks = 0;
        for (BlockType block : BlockType.getAssetMap().getAssetMap().values()) {
            String id = block == null ? null : block.getId();
            if (id != null && id.contains(MuseumInteriorProtection.MUSEUM_BLOCK_PREFIX)) {
                museumBlocks++;
                if (!MuseumInteriorProtection.freeToUse(block)) {
                    wrong.add(id + " (a museum block) would be refused");
                }
            }
        }
        require(wrong.isEmpty() && seen >= 7 && museumBlocks > 0, "use", "wrong " + wrong + ", " + seen + " of 9 blocks known, " + museumBlocks + " museum blocks");
        facts.add("All " + museumBlocks + " museum block types and states stay usable.");
        facts.add("Use for whoever may not build: open on " + free + ", refused quietly on " + ordinary + " (" + seen + " of 9 blocks known).");
    }

    /** Interior thread. Spawns one vanilla creature. */
    private static void spawnForeign(World world, Vector3d at) {
        int roleIndex = NPCPlugin.get().getIndex(FOREIGN);
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(FOREIGN);
        require(roleIndex >= 0 && asset != null, "foreign", "no " + FOREIGN + " role or model");
        var spawned = NPCPlugin.get().spawnEntity(world.getEntityStore().getStore(), roleIndex, at, new Rotation3f(0f, 0f, 0f),
            Model.createScaledModel(asset, 1f), (npc, ref, store) -> {});
        require(spawned != null && spawned.first() != null, "foreign", "the " + FOREIGN + " could not be spawned");
    }

    /** Interior thread. NPCs in memory: "museum" (a museum role) and "foreign". */
    private static Map<String, Integer> roles(World world) {
        Map<String, Integer> counts = new TreeMap<>();
        world.getEntityStore().getStore().forEachChunk(NPCComponent.getComponentType(),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    NPCComponent npc = chunk.getComponent(index, NPCComponent.getComponentType());
                    String role = npc == null ? null : npc.getRoleName();
                    counts.merge(MuseumForeignCreatures.isMuseumRole(role) ? "museum" : "foreign", 1, Integer::sum);
                }
            });
        return counts;
    }

    /**
     * {@code /ah test museumguardread}: what a headless player's presses did, read by the server. For every loaded
     * museum interior: its gameplay config, the foreign creatures, the museum's rabbits and the patrons. For every
     * player in any world: where they stand, the water cells within three cells of them (seven by five by seven), and
     * the lanterns, chandeliers, braziers, the Scarecrow and the Rootstone within four cells, by block id and state.
     */
    static final class Read extends AbstractAsyncCommand {
        Read() {
            super("museumguardread", "Walk-in Museum: read fluids, lantern states and creatures near every player (for the guard proofs)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            List<CompletableFuture<String>> lines = new ArrayList<>();
            for (World world : Universe.get().getWorlds().values()) {
                lines.add(CompletableFuture.supplyAsync(() -> readWorld(world), world).exceptionally(error -> world.getName() + ": " + error));
            }
            return CompletableFuture.allOf(lines.toArray(CompletableFuture[]::new)).thenRun(() -> {
                for (CompletableFuture<String> line : lines) {
                    String text = line.join();
                    if (text.isEmpty()) {
                        continue;
                    }
                    ctx.sendMessage(Message.raw("Museum guard read: " + text));
                    LOG.atInfo().log("Museum guard read: %s", text);
                }
            });
        }

        private static String readWorld(World world) {
            StringBuilder out = new StringBuilder();
            if (MuseumInteriorService.isInterior(world)) {
                int rabbits = 0;
                for (Map.Entry<String, Integer> entry : roleCounts(world).entrySet()) {
                    if (entry.getKey().contains(MuseumForeignCreatures.MUSEUM_ROLE_MARK) && entry.getKey().contains("Rabbit")) {
                        rabbits += entry.getValue();
                    }
                }
                List<String> foreign = new ArrayList<>();
                for (MuseumForeignCreatures.Foreign f : MuseumForeignCreatures.list(world)) {
                    foreign.add(f.role() + " at " + String.format("%.1f,%.1f,%.1f", f.x(), f.y(), f.z()));
                }
                out.append(world.getName()).append(": config ").append(world.getWorldConfig().getGameplayConfig())
                    .append(", placement allowed ").append(world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed())
                    .append(", museum rabbits ").append(rabbits).append(", foreign creatures ").append(foreign)
                    .append(", patrons ").append(MuseumPatrons.count(world)).append(". ");
            }
            for (com.hypixel.hytale.server.core.universe.PlayerRef player : world.getPlayerRefs()) {
                Transform at = player.getTransform();
                if (at == null) {
                    continue;
                }
                int px = (int) Math.floor(at.getPosition().x);
                int py = (int) Math.floor(at.getPosition().y);
                int pz = (int) Math.floor(at.getPosition().z);
                List<String> water = new ArrayList<>();
                for (int x = px - 3; x <= px + 3; x++) {
                    for (int y = py - 2; y <= py + 2; y++) {
                        for (int z = pz - 3; z <= pz + 3; z++) {
                            if (MuseumFixtures.fluidAt(world, x, y, z) != 0) {
                                water.add(x + "," + y + "," + z);
                            }
                        }
                    }
                }
                List<String> blocks = new ArrayList<>();
                for (int x = px - 4; x <= px + 4; x++) {
                    for (int y = py - 2; y <= py + 4; y++) {
                        for (int z = pz - 4; z <= pz + 4; z++) {
                            int id = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockId(world, x, y, z);
                            BlockType block = id <= 0 ? null : BlockType.getAssetMap().getAsset(id);
                            String name = block == null ? null : block.getId();
                            if (name != null && (name.contains("Lantern") || name.contains("Chandelier") || name.contains("Brazier")
                                || name.contains("Scarecrow") || name.contains("Rootstone"))) {
                                blocks.add(name + " at " + x + "," + y + "," + z);
                            }
                        }
                    }
                }
                out.append("rabbits near ").append(rabbitsNear(world, px, py, pz, MuseumInteriorService.isInterior(world) ? 200 : 12)).append("; ");
                out.append("player ").append(player.getUsername()).append(" in ").append(world.getName()).append(" at ").append(px).append(',').append(py).append(',').append(pz)
                    .append(": ").append(water.size()).append(" fluid cells near ").append(water).append("; blocks ").append(blocks).append(". ");
            }
            return out.toString().trim();
        }
    }

    /** Interior or town thread. Every NPC whose role names a rabbit within this many cells: role, network id, position. */
    private static List<String> rabbitsNear(World world, int px, int py, int pz, int radius) {
        List<String> found = new ArrayList<>();
        world.getEntityStore().getStore().forEachChunk(NPCComponent.getComponentType(),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    NPCComponent npc = chunk.getComponent(index, NPCComponent.getComponentType());
                    var transform = chunk.getComponent(index, com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType());
                    var network = chunk.getComponent(index, com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId.getComponentType());
                    String role = npc == null ? null : npc.getRoleName();
                    if (role == null || !role.contains("Rabbit") || transform == null) {
                        continue;
                    }
                    Vector3d at = transform.getPosition();
                    if (Math.abs(at.x - px) > radius || Math.abs(at.z - pz) > radius || Math.abs(at.y - py) > radius) {
                        continue;
                    }
                    found.add(role + " id " + (network == null ? "?" : network.getId()) + " at " + String.format("%.1f,%.1f,%.1f", at.x, at.y, at.z));
                }
            });
        return found;
    }
    /**
     * {@code /ah test museumguarddoor} (player): writes a Museum Door block two cells east of the player, on the
     * player's own world, and says whether any town's borders hold that cell. A headless player then presses it (the
     * Door's rule, decision D2).
     */
    static final class DoorHere extends com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand {
        DoorHere() {
            super("museumguarddoor", "Walk-in Museum: write a Museum Door two cells east of you (for the Door proofs)");
            setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull com.hypixel.hytale.component.Store<EntityStore> store,
            @Nonnull com.hypixel.hytale.component.Ref<EntityStore> ref, @Nonnull com.hypixel.hytale.server.core.universe.PlayerRef playerRef, @Nonnull World world) {
            Transform at = playerRef.getTransform();
            int x = (int) Math.floor(at.getPosition().x) + 2;
            int y = (int) Math.floor(at.getPosition().y);
            int z = (int) Math.floor(at.getPosition().z);
            boolean written = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockByKey(world, x, y, z, "Aetherhaven_Museum_Door", 0);
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            TownRecord town = plugin == null ? null : AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin).findTownContainingBlock(world.getName(), x, z);
            String text = "Museum guard door: Aetherhaven_Museum_Door written=" + written + " at " + x + "," + y + "," + z + " in " + world.getName()
                + "; inside the borders of " + (town == null ? "NO town" : "town " + town.getTownId() + " (has a Museum: " + MuseumService.hasMuseum(plugin, town) + ")");
            ctx.sendMessage(Message.raw(text));
            LOG.atInfo().log(text);
        }
    }
    private static Map<String, Integer> roleCounts(World world) {
        Map<String, Integer> counts = new TreeMap<>();
        world.getEntityStore().getStore().forEachChunk(NPCComponent.getComponentType(),
            (ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer) -> {
                for (int index = 0; index < chunk.size(); index++) {
                    NPCComponent npc = chunk.getComponent(index, NPCComponent.getComponentType());
                    String role = npc == null ? null : npc.getRoleName();
                    counts.merge(role == null ? "(none)" : role, 1, Integer::sum);
                }
            });
        return counts;
    }
}