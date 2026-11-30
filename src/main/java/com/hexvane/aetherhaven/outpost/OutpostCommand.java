package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.landmark.LandmarkRecord;
import com.hexvane.aetherhaven.landmark.LandmarkRegistry;
import com.hexvane.aetherhaven.landmark.LandmarksFeature;
import com.hexvane.aetherhaven.outpost.OutpostClaimService.Found;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.town.TownTerritoryBypassAccess;
import com.hexvane.aetherhaven.town.TownTerritoryClaims;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * {@code /ah outpost}: admin view and test controls for outposts. Operators only.
 *
 * <pre>
 * /ah outpost list                      every outpost of this world: town, ring, standard, posts
 * /ah outpost socket                    TEST: put the stand-in socket block at the nearest landmark's socket cell
 * /ah outpost raise                     raise a standard for your town on the nearest landmark, with every check
 * /ah outpost lower                     lower the nearest standard as an admin
 * /ah outpost level &lt;n&gt;                 TEST: count every town as this level for the outpost cap (0 = real level)
 * /ah outpost reconcile                 run the load time reconcile now
 * /ah outpost block &lt;x&gt; &lt;y&gt; &lt;z&gt;         print the block in a loaded cell
 * /ah outpost probe &lt;player&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt;  raise real break, place and use events for that player at a cell
 * /ah outpost raiseitem                 as raise, but takes a Town Standard from your pack as the item does
 * /ah outpost use                       use the nearest standard as yourself, as pressing the use key on it does
 * /ah outpost usesocket                 use the nearest landmark's socket as yourself, as pressing the use key on it does
 * /ah outpost posts                     dry run: where boundary posts would stand around you, placing nothing
 * /ah outpost assets                    print how the Town Standard and the raised standard loaded
 * /ah outpost testdissolve              TEST: dissolve the town that holds an outpost in this world (destroys it)
 * </pre>
 */
public final class OutpostCommand extends AbstractCommandCollection {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String DESC = OutpostClaimService.LANG + "cmd.";
    private static final int NEAR = 96;

    public OutpostCommand() {
        super("outpost", DESC + "desc");
        this.setPermissionGroups("hytale:WorldEditor");
        this.addSubCommand(new Simple("list", Action.LIST));
        this.addSubCommand(new Simple("socket", Action.SOCKET));
        this.addSubCommand(new Simple("raise", Action.RAISE));
        this.addSubCommand(new Simple("lower", Action.LOWER));
        this.addSubCommand(new Simple("reconcile", Action.RECONCILE));
        this.addSubCommand(new Simple("raiseitem", Action.RAISE_ITEM));
        this.addSubCommand(new Simple("use", Action.USE));
        this.addSubCommand(new Simple("usesocket", Action.USE_SOCKET));
        this.addSubCommand(new Simple("posts", Action.POSTS));
        this.addSubCommand(new Simple("assets", Action.ASSETS));
        this.addSubCommand(new Simple("testdissolve", Action.TEST_DISSOLVE));
        this.addSubCommand(new LevelSub());
        this.addSubCommand(new BlockSub());
        this.addSubCommand(new ProbeSub());
        this.addSubCommand(new OutpostRepairCommand());
        this.addSubCommand(new OutpostResidentsCommand());
        this.addSubCommand(new OutpostUpgradeCommand());
    }

    private enum Action {
        LIST,
        SOCKET,
        RAISE,
        LOWER,
        RECONCILE,
        RAISE_ITEM,
        USE,
        USE_SOCKET,
        POSTS,
        ASSETS,
        TEST_DISSOLVE
    }

    /** To the sender and to the server log, so a test run can read the answer from either. */
    private static void say(@Nonnull CommandContext ctx, @Nonnull String text) {
        ctx.sendMessage(Message.raw(text));
        LOG.atInfo().log("[outpost] %s", text);
    }

    private static void say(@Nonnull CommandContext ctx, @Nonnull Message message, @Nonnull String logText) {
        ctx.sendMessage(message);
        LOG.atInfo().log("[outpost] %s", logText);
    }

    @Nullable
    private static int[] feet(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        if (t == null) {
            return null;
        }
        Vector3d p = t.getPosition();
        return new int[] {(int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)};
    }

    @Nullable
    private static LandmarkRecord nearestLandmark(@Nonnull World world, @Nonnull int[] at) {
        LandmarkRecord best = null;
        long bestSq = (long) NEAR * NEAR;
        for (LandmarkRecord r : LandmarkRegistry.all(world)) {
            int[] centre = OutpostTerritory.centreOf(r.bounds());
            long dx = centre[0] - at[0];
            long dz = centre[1] - at[2];
            long d = dx * dx + dz * dz;
            if (d <= bestSq) {
                best = r;
                bestSq = d;
            }
        }
        return best;
    }

    @Nonnull
    private static String describeBlock(@Nonnull World world, int x, int y, int z) {
        if (!ChunkSectionBlockUtil.isChunkInMemory(world, x, z)) {
            return "not loaded";
        }
        BlockType type = ChunkSectionBlockUtil.blockType(world, x, y, z);
        int filler = ChunkSectionBlockUtil.filler(world, x, y, z);
        // A cell that is one part of a block several cells big says so: its own type reads as the whole block's.
        return (type == null || type.getId() == null ? "Empty" : type.getId()) + (filler != 0 ? " (part " + filler + " of a larger block)" : "");
    }

    private static final class Simple extends AbstractPlayerCommand {
        private final Action action;

        Simple(@Nonnull String name, @Nonnull Action action) {
            super(name, DESC + name);
            this.setPermissionGroups("hytale:WorldEditor");
            this.action = action;
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            int[] at = feet(store, ref);
            if (plugin == null || at == null) {
                return;
            }
            switch (action) {
                case LIST -> list(ctx, world, plugin);
                case RECONCILE -> say(ctx, "Reconcile changed " + OutpostClaimService.reconcile(world, plugin) + " landmarks.");
                case SOCKET -> socket(ctx, world, at);
                case RAISE -> raise(ctx, world, plugin, store, ref, playerRef, at, false);
                case RAISE_ITEM -> raise(ctx, world, plugin, store, ref, playerRef, at, true);
                case LOWER -> lower(ctx, world, plugin, store, ref, playerRef, at);
                case USE -> use(ctx, world, plugin, store, ref, playerRef, at);
                case USE_SOCKET -> {
                    int[] cell = socketOf(world, at);
                    if (cell == null) {
                        say(ctx, "No landmark with a socket within " + NEAR + " blocks.");
                    } else {
                        String before = describeBlock(world, cell[0], cell[1], cell[2]);
                        com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets.useAsPlayer(world, ref, cell[0], cell[1], cell[2]);
                        say(ctx, "socket use at " + cell[0] + "," + cell[1] + "," + cell[2] + " by " + playerRef.getUsername()
                            + ": the cell held " + before + " and now holds " + describeBlock(world, cell[0], cell[1], cell[2]));
                    }
                }
                case POSTS -> {
                    for (String line : OutpostBorderPosts.dryRun(world, at[0], at[2], 24)) {
                        say(ctx, "posts dry run: " + line);
                    }
                }
                case ASSETS -> assets(ctx);
                case TEST_DISSOLVE -> testDissolve(ctx, world, plugin, store);
            }
        }

        @Nullable
        private static Found nearestOutpost(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull int[] at) {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            Found best = null;
            long bestSq = Long.MAX_VALUE;
            for (TownRecord t : tm.allTowns()) {
                List<OutpostRecord> outposts = t.peekOutposts();
                if (outposts == null || !world.getName().equals(t.getWorldName())) {
                    continue;
                }
                for (OutpostRecord o : outposts) {
                    long dx = o.centreX() - at[0];
                    long dz = o.centreZ() - at[2];
                    if (o.standardPos() != null && dx * dx + dz * dz < bestSq) {
                        best = new Found(t, o);
                        bestSq = dx * dx + dz * dz;
                    }
                }
            }
            return best;
        }

        private static void use(
            @Nonnull CommandContext ctx, @Nonnull World world, @Nonnull AetherhavenPlugin plugin,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef, @Nonnull int[] at
        ) {
            Found found = nearestOutpost(world, plugin, at);
            if (found == null) {
                say(ctx, "No outpost in this world.");
                return;
            }
            int[] s = found.outpost().standardPos();
            Message answer = LowerStandardInteraction.use(
                world, plugin, store, ref, playerRef.getUuid(), s[0], s[1], s[2], System.currentTimeMillis());
            if (answer == null) {
                say(ctx, "use of the standard at " + s[0] + "," + s[1] + "," + s[2] + " by " + playerRef.getUsername()
                    + " opened its page; " + OutpostRepairService.describe(world, plugin, found.town(), found.outpost()));
                return;
            }
            say(ctx, answer, "use of the standard at " + s[0] + "," + s[1] + "," + s[2] + " by " + playerRef.getUsername()
                + " answered " + answer.getMessageId() + "; the outpost "
                + (OutpostClaimService.findByStandard(world, plugin, s[0], s[1], s[2]) == null ? "is gone" : "still stands"));
        }

        private static void assets(@Nonnull CommandContext ctx) {
            Item item = Item.getAssetMap().getAsset(OutpostClaimService.STANDARD_ITEM);
            if (item == null) {
                say(ctx, "assets: item " + OutpostClaimService.STANDARD_ITEM + " did NOT load.");
            } else {
                String rootId = item.getInteractions().get(InteractionType.Secondary);
                RootInteraction root = rootId == null ? null : RootInteraction.getAssetMap().getAsset(rootId);
                say(ctx, "assets: item " + item.getId() + " Secondary root=" + rootId + " steps=" + describeSteps(root)
                    + " hudKeyName=" + (root == null ? null : root.getHudInputBindingEntry()));
            }
            for (String id : new String[] {OutpostClaimService.RAISED_BLOCK, OutpostBorderPosts.POST_BLOCK,
                OutpostClaimService.TEST_SOCKET_BLOCK, OutpostClaimService.SOCKET_BLOCK}) {
                BlockType block = BlockType.getAssetMap().getAsset(id);
                if (block == null) {
                    say(ctx, "assets: block " + id + " is not loaded.");
                    continue;
                }
                String rootId = block.getInteractions() == null ? null : block.getInteractions().get(InteractionType.Use);
                RootInteraction root = rootId == null ? null : RootInteraction.getAssetMap().getAsset(rootId);
                say(ctx, "assets: block " + id + " Use root=" + rootId + " steps=" + describeSteps(root)
                    + " hint=" + block.getInteractionHint() + " hitbox=" + block.getHitboxType());
            }
        }

        @Nonnull
        private static String describeSteps(@Nullable RootInteraction root) {
            if (root == null) {
                return "none";
            }
            StringBuilder out = new StringBuilder("[");
            for (String id : root.getInteractionIds()) {
                Interaction step = Interaction.getAssetMap().getAsset(id);
                out.append(step == null ? "missing " + id : step.getClass().getSimpleName()).append(' ');
            }
            return out.toString().trim() + "]";
        }

        private static void testDissolve(
            @Nonnull CommandContext ctx, @Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store
        ) {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            for (TownRecord t : tm.allTowns()) {
                if (t.peekOutposts() == null || !world.getName().equals(t.getWorldName())) {
                    continue;
                }
                int outposts = t.peekOutposts().size();
                String name = t.getDisplayName();
                com.hexvane.aetherhaven.town.TownDissolutionService.dissolveTown(world, plugin, t, store);
                say(ctx, "TEST: dissolved " + name + ", which held " + outposts + " outposts. Town still known: "
                    + (tm.getTown(t.getTownId()) != null) + ". Chunks waiting: " + OutpostPending.anyWaiting(world.getName()));
                return;
            }
            say(ctx, "TEST: no town in this world holds an outpost; nothing was dissolved.");
        }

        private static void list(@Nonnull CommandContext ctx, @Nonnull World world, @Nonnull AetherhavenPlugin plugin) {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            int count = 0;
            for (TownRecord t : tm.allTowns()) {
                List<OutpostRecord> outposts = t.peekOutposts();
                if (outposts == null || !world.getName().equals(t.getWorldName())) {
                    continue;
                }
                for (OutpostRecord o : outposts) {
                    count++;
                    int[] s = o.standardPos();
                    say(ctx, t.getDisplayName() + ": outpost " + o.id() + " landmark " + o.landmarkId()
                        + " centre " + o.centreX() + "," + o.centreZ() + " radius " + o.radius() + " (max " + o.maxRadius() + ")"
                        + " stage " + o.stage()
                        + " standard " + (s == null ? "none" : s[0] + "," + s[1] + "," + s[2] + "=" + describeBlock(world, s[0], s[1], s[2]))
                        + " replaced " + o.replacedBlock()
                        + " posts " + o.posts().size() + " waiting " + (o.hasPendingPosts() ? o.pendingPosts().size() : 0)
                        + " townLevel " + OutpostClaimService.townLevel(t)
                        + " cap " + OutpostClaimRules.capFor(OutpostClaimService.townLevel(t))
                        + " claimedChunks " + t.getClaimedTerritoryChunks().size());
                    StringBuilder posts = new StringBuilder("  posts:");
                    for (int[] p : o.posts()) {
                        posts.append(' ').append(p[0]).append(',').append(p[1]).append(',').append(p[2]).append('=')
                            .append(describeBlock(world, p[0], p[1], p[2]));
                    }
                    say(ctx, posts.toString());
                }
            }
            say(ctx, "Outposts in this world: " + count + ". Chunks waiting: " + OutpostPending.anyWaiting(world.getName()));
        }

        private static void socket(@Nonnull CommandContext ctx, @Nonnull World world, @Nonnull int[] at) {
            if (!LandmarksFeature.enabled()) {
                say(ctx, "Landmarks are switched off.");
                return;
            }
            LandmarkRecord r = nearestLandmark(world, at);
            List<int[]> cells = r == null ? List.of() : OutpostClaimService.socketCells(r);
            if (cells.isEmpty()) {
                say(ctx, "No landmark with a socket within " + NEAR + " blocks.");
                return;
            }
            int[] cell = cells.get(0);
            if (!ChunkSectionBlockUtil.isChunkInMemory(world, cell[0], cell[2])) {
                say(ctx, "The socket cell is not loaded.");
                return;
            }
            String before = describeBlock(world, cell[0], cell[1], cell[2]);
            boolean ok = ChunkSectionBlockUtil.setBlockByKey(world, cell[0], cell[1], cell[2], OutpostClaimService.TEST_SOCKET_BLOCK, 0);
            say(ctx, "TEST socket " + (ok ? "placed" : "NOT placed") + " at " + cell[0] + "," + cell[1] + "," + cell[2]
                + " (was " + before + ") for landmark " + r.id() + ".");
        }

        @Nullable
        private static int[] socketOf(@Nonnull World world, @Nonnull int[] at) {
            LandmarkRecord r = nearestLandmark(world, at);
            if (r == null) {
                return null;
            }
            // The cell the socket was really placed in comes first: on rough ground it is not the type's own cell.
            com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets.Placed saved =
                com.hexvane.aetherhaven.landmark.recognise.LandmarkSockets.of(r);
            if (saved != null) {
                return new int[] {saved.x(), saved.y(), saved.z()};
            }
            List<int[]> cells = OutpostClaimService.socketCells(r);
            for (int[] cell : cells) {
                if (ChunkSectionBlockUtil.isChunkInMemory(world, cell[0], cell[2])) {
                    BlockType type = ChunkSectionBlockUtil.blockType(world, cell[0], cell[1], cell[2]);
                    String id = type == null ? null : type.getId();
                    if (OutpostClaimService.isSocketBlockId(id) || OutpostClaimService.RAISED_BLOCK.equals(id)) {
                        return cell;
                    }
                }
            }
            return cells.isEmpty() ? null : cells.get(0);
        }

        private static void raise(
            @Nonnull CommandContext ctx, @Nonnull World world, @Nonnull AetherhavenPlugin plugin,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef, @Nonnull int[] at,
            boolean consume
        ) {
            if (!LandmarksFeature.enabled()) {
                OutpostClaimService.Outcome off =
                    OutpostClaimService.raise(world, plugin, store, ref, playerRef.getUuid(), at[0], at[1], at[2], false);
                say(ctx, off.message(), "raise refused: " + off.refusal());
                return;
            }
            int[] cell = socketOf(world, at);
            if (cell == null) {
                say(ctx, "No landmark with a socket within " + NEAR + " blocks.");
                return;
            }
            OutpostClaimService.Outcome outcome =
                OutpostClaimService.raise(world, plugin, store, ref, playerRef.getUuid(), cell[0], cell[1], cell[2], consume);
            say(ctx, outcome.message(), "raise at " + cell[0] + "," + cell[1] + "," + cell[2] + " by " + playerRef.getUsername()
                + (consume ? " (taking the item)" : "") + ": "
                + (outcome.ok() ? "CLAIMED" : "REFUSED " + outcome.refusal() + " " + outcome.message().getMessageId()));
        }

        private static void lower(
            @Nonnull CommandContext ctx, @Nonnull World world, @Nonnull AetherhavenPlugin plugin,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef playerRef, @Nonnull int[] at
        ) {
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            OutpostRecord best = null;
            long bestSq = Long.MAX_VALUE;
            for (TownRecord t : tm.allTowns()) {
                List<OutpostRecord> outposts = t.peekOutposts();
                if (outposts == null || !world.getName().equals(t.getWorldName())) {
                    continue;
                }
                for (OutpostRecord o : outposts) {
                    long dx = o.centreX() - at[0];
                    long dz = o.centreZ() - at[2];
                    if (o.standardPos() != null && dx * dx + dz * dz < bestSq) {
                        best = o;
                        bestSq = dx * dx + dz * dz;
                    }
                }
            }
            if (best == null) {
                say(ctx, "No outpost in this world.");
                return;
            }
            int[] s = best.standardPos();
            OutpostClaimService.Outcome outcome =
                OutpostClaimService.lowerByPlayer(world, plugin, store, ref, playerRef.getUuid(), s[0], s[1], s[2], true);
            say(ctx, outcome.message(), "admin lower at " + s[0] + "," + s[1] + "," + s[2] + ": " + (outcome.ok() ? "LOWERED" : "REFUSED"));
        }
    }

    private static final class LevelSub extends AbstractPlayerCommand {
        private final RequiredArg<Integer> levelArg = this.withRequiredArg("level", DESC + "level.arg", ArgTypes.INTEGER);

        LevelSub() {
            super("level", DESC + "level");
            this.setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            int level = levelArg.get(ctx);
            OutpostClaimService.setLevelOverrideForTests(level <= 0 ? null : level);
            say(ctx, level <= 0
                ? "TEST: towns use their real level for the outpost cap again."
                : "TEST: every town counts as level " + level + " for the outpost cap (" + OutpostClaimRules.capFor(level)
                    + " outposts) until the server stops.");
        }
    }

    private static final class BlockSub extends AbstractPlayerCommand {
        private final RequiredArg<Integer> xArg = this.withRequiredArg("x", DESC + "coord.arg", ArgTypes.INTEGER);
        private final RequiredArg<Integer> yArg = this.withRequiredArg("y", DESC + "coord.arg", ArgTypes.INTEGER);
        private final RequiredArg<Integer> zArg = this.withRequiredArg("z", DESC + "coord.arg", ArgTypes.INTEGER);

        BlockSub() {
            super("block", DESC + "block");
            this.setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            int x = xArg.get(ctx);
            int y = yArg.get(ctx);
            int z = zArg.get(ctx);
            say(ctx, "block " + x + "," + y + "," + z + " = " + describeBlock(world, x, y, z));
        }
    }

    /**
     * Raises the same break, place and use events a client action would, on the named player, and reports whether the
     * town territory guards cancelled each. The events are not carried out: nothing in the world changes.
     */
    private static final class ProbeSub extends AbstractPlayerCommand {
        private final RequiredArg<String> playerArg = this.withRequiredArg("player", DESC + "probe.player", ArgTypes.STRING);
        private final RequiredArg<Integer> xArg = this.withRequiredArg("x", DESC + "coord.arg", ArgTypes.INTEGER);
        private final RequiredArg<Integer> yArg = this.withRequiredArg("y", DESC + "coord.arg", ArgTypes.INTEGER);
        private final RequiredArg<Integer> zArg = this.withRequiredArg("z", DESC + "coord.arg", ArgTypes.INTEGER);

        ProbeSub() {
            super("probe", DESC + "probe");
            this.setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            String want = playerArg.get(ctx).trim();
            PlayerRef target = null;
            for (PlayerRef p : world.getPlayerRefs()) {
                if (p.getUsername().equalsIgnoreCase(want)) {
                    target = p;
                }
            }
            Ref<EntityStore> targetRef = target == null ? null : target.getReference();
            if (plugin == null || targetRef == null || !targetRef.isValid()) {
                say(ctx, "probe: no player named " + want + " in this world.");
                return;
            }
            int x = xArg.get(ctx);
            int y = yArg.get(ctx);
            int z = zArg.get(ctx);
            Player player = store.getComponent(targetRef, Player.getComponentType());
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            TownRecord land = TownTerritoryClaims.findTownContainingBlock(tm.allTowns(), world.getName(), x, z);
            BlockType here = ChunkSectionBlockUtil.isChunkInMemory(world, x, z) ? ChunkSectionBlockUtil.blockType(world, x, y, z) : null;
            BlockType subject = here != null && here != BlockType.EMPTY ? here : BlockType.getAssetMap().getAsset("Rock_Stone");
            if (subject == null) {
                say(ctx, "probe: no block type to raise events with.");
                return;
            }
            Vector3i cell = new Vector3i(x, y, z);
            BreakBlockEvent breaking = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(cell), subject);
            store.invoke(targetRef, breaking);
            PlaceBlockEvent placing = new PlaceBlockEvent(world.getChunkStore(), new ItemStack("Rock_Stone", 1), new Vector3i(cell), RotationTuple.NONE);
            store.invoke(targetRef, placing);
            UseBlockEvent.Pre using = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, null, new Vector3i(cell), subject);
            store.invoke(targetRef, using);
            say(ctx, "probe " + target.getUsername() + " at " + x + "," + y + "," + z
                + " block=" + (subject.getId())
                + " land=" + (land == null ? "none" : land.getDisplayName()
                    + (TownTerritoryClaims.containsClaimedChunk(land, com.hypixel.hytale.math.util.ChunkUtil.chunkCoordinate(x),
                        com.hypixel.hytale.math.util.ChunkUtil.chunkCoordinate(z)) ? " (town chunk)" : " (outpost ring)"))
                + " gameMode=" + (player == null ? "?" : player.getGameMode())
                + " bypass=" + (player != null && TownTerritoryBypassAccess.canModifyAnyTownClaim(target, player))
                + " breakCancelled=" + breaking.isCancelled()
                + " placeCancelled=" + placing.isCancelled()
                + " useCancelled=" + using.isCancelled());
        }
    }
}
