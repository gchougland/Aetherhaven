package com.hexvane.aetherhaven.outpost;

import com.hexvane.aetherhaven.AetherhavenPlugin;
import com.hexvane.aetherhaven.construction.MaterialRequirement;
import com.hexvane.aetherhaven.construction.PlotMaterialDepositService;
import com.hexvane.aetherhaven.outpost.OutpostClaimService.Found;
import com.hexvane.aetherhaven.posting.NpcPosting;
import com.hexvane.aetherhaven.posting.PostingEngine;
import com.hexvane.aetherhaven.posting.PostingReconciler;
import com.hexvane.aetherhaven.town.AetherhavenWorldRegistries;
import com.hexvane.aetherhaven.town.PlotInstance;
import com.hexvane.aetherhaven.town.TownManager;
import com.hexvane.aetherhaven.town.TownRecord;
import com.hexvane.aetherhaven.townsfolk.TownsfolkProgress;
import com.hexvane.aetherhaven.townsfolk.TownsfolkProgressService;
import com.hexvane.aetherhaven.townsfolk.TownsfolkSkill;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * {@code /ah outpost repair ...}: admin and test commands for outpost repairs. Each answers to the sender and to the
 * server log, so a test run can read where a repair stands over time.
 */
final class OutpostRepairCommand extends AbstractCommandCollection {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String DESC = OutpostClaimService.LANG + "cmd.repair.";

    OutpostRepairCommand() {
        super("repair", DESC + "desc");
        this.setPermissionGroups("hytale:WorldEditor");
        this.addSubCommand(new Simple("status"));
        this.addSubCommand(new Simple("deposit"));
        this.addSubCommand(new Simple("give"));
        this.addSubCommand(new Simple("candidates"));
        this.addSubCommand(new Simple("lines"));
        this.addSubCommand(new Simple("page"));
        this.addSubCommand(new Simple("testtown"));
        this.addSubCommand(new Simple("crate"));
        this.addSubCommand(new Simple("bedtest"));
        this.addSubCommand(new CrewSub());
        this.addSubCommand(new SkillSub());
    }

    private static void say(@Nonnull CommandContext ctx, @Nonnull String text) {
        ctx.sendMessage(Message.raw(text));
        LOG.atInfo().log("[repair] %s", text);
    }

    @Nullable
    private static Found nearest(@Nonnull World world, @Nonnull AetherhavenPlugin plugin, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
        Found best = null;
        double bestSq = Double.MAX_VALUE;
        for (TownRecord town : tm.allTowns()) {
            List<OutpostRecord> outposts = town.peekOutposts();
            if (outposts == null || !world.getName().equals(town.getWorldName())) {
                continue;
            }
            for (OutpostRecord o : outposts) {
                Vector3d p = t == null ? new Vector3d() : t.getPosition();
                double dx = o.centreX() - p.x;
                double dz = o.centreZ() - p.z;
                if (dx * dx + dz * dz < bestSq) {
                    bestSq = dx * dx + dz * dz;
                    best = new Found(town, o);
                }
            }
        }
        return best;
    }

    private static final class Simple extends AbstractPlayerCommand {
        private final String what;

        Simple(@Nonnull String what) {
            super(what, DESC + what);
            this.setPermissionGroups("hytale:WorldEditor");
            this.what = what;
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            if (plugin != null && "testtown".equals(what)) {
                // A bare town with a charter and an elder, for test servers where the starter town finds no flat ground.
                TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
                if (t == null) {
                    return;
                }
                Vector3d p = t.getPosition();
                TownRecord made = com.hexvane.aetherhaven.charter.TownFoundingService.foundWithNewCharter(
                    world, plugin, playerRef.getUuid(), playerRef.getUsername(),
                    new org.joml.Vector3i((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)),
                    com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None, new java.util.Random(7));
                say(ctx, made == null ? "TEST repair testtown: no town was made (you have one here, or land overlaps)."
                    : "TEST repair testtown: founded " + made.getDisplayName() + " " + made.getTownId() + " with its charter at "
                        + made.getCharterX() + "," + made.getCharterY() + "," + made.getCharterZ());
                return;
            }
            if ("bedtest".equals(what)) {
                // Sets one bed at each of the four turns in the air above the player through the very call a finishing
                // pass uses for furniture (outpost crews and town builders alike), reports its cells, removes it.
                TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
                if (t == null) {
                    return;
                }
                int x = (int) Math.floor(t.getPosition().x);
                int y = (int) Math.floor(t.getPosition().y) + 6;
                int z = (int) Math.floor(t.getPosition().z);
                var beds = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap();
                int bedId = beds.getIndex("Furniture_Tavern_Bed");
                com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation[] turns = {
                    com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None,
                    com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.Ninety,
                    com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.OneEighty,
                    com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.TwoSeventy};
                for (var turn : turns) {
                    int rotation = com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple.of(
                        turn, com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation.None).index();
                    boolean placed = com.hexvane.aetherhaven.construction.ConstructionPasteOps.restoreSinglePrefabCell(world,
                        new org.joml.Vector3i(x, y, z),
                        new com.hexvane.aetherhaven.construction.ConstructionPasteOps.PendingBlock(0, 0, 0, bedId, null, 0, rotation, 0, 0, 0));
                    StringBuilder cells = new StringBuilder();
                    int count = 0;
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dy = 0; dy <= 1; dy++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                var type = com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.blockType(world, x + dx, y + dy, z + dz);
                                if (type != null && type != com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY) {
                                    count++;
                                    cells.append(' ').append(dx).append(',').append(dy).append(',').append(dz).append("=part")
                                        .append(com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.filler(world, x + dx, y + dy, z + dz));
                                }
                            }
                        }
                    }
                    // Emptying the origin with no flags takes its other cells away with it.
                    com.hexvane.aetherhaven.world.ChunkSectionBlockUtil.setBlockEmpty(world, x, y, z, 0);
                    say(ctx, "TEST repair bedtest: turn " + turn + " placed=" + placed + " cells=" + count + " (offset=part):" + cells);
                }
                return;
            }
            if ("crate".equals(what)) {
                int[] crate = OutpostRepairService.lastCrate(world);
                say(ctx, crate == null ? "repair crate: no salvage crate was filled in this world since the server started."
                    : "repair crate: the last salvage crate is at " + crate[0] + "," + crate[1] + "," + crate[2] + " and holds "
                        + OutpostRepairService.crateContents(world, crate[0], crate[1], crate[2]));
                return;
            }
            Found found = plugin == null ? null : nearest(world, plugin, store, ref);
            if (plugin == null || found == null) {
                say(ctx, "No outpost in this world.");
                return;
            }
            TownRecord town = found.town();
            OutpostRecord outpost = found.outpost();
            switch (what) {
                case "status" -> {
                    say(ctx, "repair status " + outpost + ": " + OutpostRepairService.describe(world, plugin, town, outpost));
                    Map<String, NpcPosting> postings = town.getPostingsOrNull();
                    for (String key : OutpostRepairService.crewKeys(town, outpost)) {
                        NpcPosting p = postings == null ? null : postings.get(key);
                        StringBuilder line = new StringBuilder("  crew ").append(key).append(" entity=")
                            .append(p == null ? null : p.getEntityUuid()).append(" transit=").append(p != null && p.inTransit());
                        for (PostingReconciler.LiveCopy copy : PostingEngine.liveCopies(store, town.getTownId(), key)) {
                            line.append(String.format(Locale.ROOT, " [%.1f, %.1f, %.1f]", copy.x(), copy.y(), copy.z()));
                        }
                        say(ctx, line.toString());
                    }
                }
                case "deposit" -> say(ctx, "repair deposit: took "
                    + OutpostRepairService.deposit(world, plugin, store, ref, town, outpost) + " items from "
                    + playerRef.getUsername() + "; " + OutpostRepairService.describe(world, plugin, town, outpost));
                case "give" -> {
                    OutpostRepairService.Job giveJob = OutpostRepairService.jobOf(town, outpost);
                    PlotInstance plot = giveJob == null ? null : giveJob.plot();
                    Player player = store.getComponent(ref, Player.getComponentType());
                    if (plot == null || player == null) {
                        say(ctx, "repair give: no repair plot.");
                        return;
                    }
                    OutpostRepairService.ensureBill(world, plugin, town, outpost);
                    StringBuilder given = new StringBuilder();
                    for (MaterialRequirement line : OutpostRepairService.requirements(world, town, outpost)) {
                        int need = line.getCount() - PlotMaterialDepositService.depositedCount(plot, line);
                        if (need > 0 && line.getItemId() != null) {
                            player.giveItem(new ItemStack(line.getItemId(), need), ref, store);
                            given.append(' ').append(line.getItemId()).append('x').append(need);
                        }
                    }
                    say(ctx, "TEST repair give: put in " + playerRef.getUsername() + "'s bag:" + (given.isEmpty() ? " nothing" : given));
                }
                case "candidates" -> {
                    for (OutpostRepairService.Candidate c : OutpostRepairService.candidates(world, plugin, town, outpost)) {
                        say(ctx, String.format(Locale.ROOT, "  candidate %s (%s) building=%d posting=%s onCrew=%s refused=%s rate=%.3f/s portrait=%s",
                            c.characterId(), c.name(), c.buildingSkill(), c.posting(), c.onCrew(), c.why(), c.rate(), c.portrait()));
                    }
                    say(ctx, "repair candidates: cap " + OutpostRepair.crewCap(outpost.stage()));
                }
                case "lines" -> {
                    PlotInstance plot = OutpostRepairService.plotOf(town, outpost);
                    say(ctx, "repair lines: floating now " + OutpostFloatingList.liveLines(outpost.id()) + " entities "
                        + OutpostFloatingList.shown(outpost.id()) + "; would show "
                        + (plot == null ? "nothing" : OutpostFloatingList.lines(world, plugin, town, outpost, plot)));
                }
                case "page" -> {
                    OutpostStandardPage.open(ref, store, town.getTownId(), outpost.id(), null);
                    say(ctx, "repair page: opened the standard's page for " + playerRef.getUsername());
                }
                default -> say(ctx, "Unknown.");
            }
        }
    }

    private static final class CrewSub extends AbstractPlayerCommand {
        private final RequiredArg<String> whoArg = this.withRequiredArg("character", DESC + "character.arg", ArgTypes.STRING);
        private final RequiredArg<String> onArg = this.withRequiredArg("on", DESC + "on.arg", ArgTypes.STRING);

        CrewSub() {
            super("crew", DESC + "crew");
            this.setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            Found found = plugin == null ? null : nearest(world, plugin, store, ref);
            if (plugin == null || found == null) {
                say(ctx, "No outpost in this world.");
                return;
            }
            boolean on = !"off".equalsIgnoreCase(onArg.get(ctx));
            OutpostRepairService.CrewChange change =
                OutpostRepairService.setCrew(world, plugin, found.town(), found.outpost(), whoArg.get(ctx), on);
            ctx.sendMessage(change.message());
            say(ctx, "repair crew " + whoArg.get(ctx) + " " + (on ? "on" : "off") + ": ok=" + change.ok() + " answer="
                + change.message().getMessageId() + " crew now " + OutpostRepairService.crewKeys(found.town(), found.outpost()));
        }
    }

    /** Test only: there is no other quick way to give a townsfolk a building skill on a test server. */
    private static final class SkillSub extends AbstractPlayerCommand {
        private final RequiredArg<String> whoArg = this.withRequiredArg("character", DESC + "character.arg", ArgTypes.STRING);
        private final RequiredArg<Integer> levelArg = this.withRequiredArg("level", DESC + "level.arg", ArgTypes.INTEGER);

        SkillSub() {
            super("skill", DESC + "skill");
            this.setPermissionGroups("hytale:WorldEditor");
        }

        @Override
        protected void execute(
            @Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nonnull World world
        ) {
            AetherhavenPlugin plugin = AetherhavenPlugin.get();
            Found found = plugin == null ? null : nearest(world, plugin, store, ref);
            if (plugin == null || found == null) {
                say(ctx, "No outpost in this world.");
                return;
            }
            TownManager tm = AetherhavenWorldRegistries.getOrCreateTownManager(world, plugin);
            TownsfolkProgress progress = TownsfolkProgressService.getOrCreate(found.town(), tm, plugin, whoArg.get(ctx));
            progress.setSkill(TownsfolkSkill.BUILDING, levelArg.get(ctx));
            progress.setEmployed(true);
            tm.updateTown(found.town());
            say(ctx, "TEST repair skill: " + whoArg.get(ctx) + " is employed with building " + progress.skill(TownsfolkSkill.BUILDING));
        }
    }
}
