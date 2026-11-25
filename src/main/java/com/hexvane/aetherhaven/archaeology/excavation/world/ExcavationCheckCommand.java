package com.hexvane.aetherhaven.archaeology.excavation.world;

import com.hexvane.aetherhaven.archaeology.excavation.core.Board;
import com.hexvane.aetherhaven.archaeology.excavation.core.BoardGenerator;
import com.hexvane.aetherhaven.archaeology.excavation.core.BoardSolver;
import com.hexvane.aetherhaven.archaeology.excavation.core.Condition;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitLayout;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitLifecycle;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitRules;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSite;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitSiteStore;
import com.hexvane.aetherhaven.archaeology.excavation.core.PitWorld;
import com.hexvane.aetherhaven.archaeology.excavation.core.Slot;
import com.hexvane.aetherhaven.archaeology.excavation.core.Tool;
import com.hexvane.aetherhaven.world.ChunkSectionBlockUtil;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * {@code /ah test digpit}: a pit on real blocks in the default world, across a restart. Run it twice.
 *
 * <p>First run: builds a small patch of natural test ground high in the air (only where every cell is empty), checks
 * the placement refusals on it, opens a pit, works a few strokes through the same board and block writes the game uses
 * (reading the blocks back after each), repairs a cell knocked out by hand, and leaves the pit open on disk.
 *
 * <p>Second run (after a server restart): the pit's record came back from disk and every block still matches it;
 * the find is dug out, lifted into a stack with its condition, the pit is filled in and every original block is
 * compared, then the test ground is taken away again.
 */
public final class ExcavationCheckCommand extends AbstractAsyncCommand {
    /** The town id of the check's pit, so the minute pass leaves it for the second run. */
    public static final UUID CHECK_TOWN = new UUID(0L, 0x5eedL);
    static final UUID CHECK_OWNER = new UUID(0L, 0x5eeeL);
    static final int X0 = 72;
    static final int Z0 = 72;
    static final int TOP_Y = 236;
    static final String GROUND = "Soil_Dirt";
    static final String GRASS = "Soil_Grass";
    static final String PLANT = "Plant_Grass_Lush_Short";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public ExcavationCheckCommand() {
        super("digpit", "Check an excavation pit on real blocks across a restart (run twice)");
        setPermissionGroups("hytale:WorldEditor");
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        World world = Universe.get().getDefaultWorld();
        if (world == null) {
            report(ctx, "Excavation check: FAIL at setup: no default world");
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                return run(world);
            } catch (CheckFailed failed) {
                return "Excavation check: FAIL at " + failed.stage + ": " + failed.getMessage();
            } catch (RuntimeException e) {
                LOGGER.atWarning().withCause(e).log("Excavation check failed");
                return "Excavation check: FAIL at run: " + e;
            }
        }, world).handle((result, error) -> {
            report(ctx, error != null ? "Excavation check: FAIL at run: " + error : result);
            return null;
        });
    }

    @Nonnull
    static String run(@Nonnull World world) {
        PitSiteStore store = ExcavationService.store(world);
        require(store != null, "store", "the pit file of the default world cannot be read");
        PitSite existing = null;
        for (PitSite site : store.sites()) {
            if (CHECK_TOWN.equals(site.townId())) {
                existing = site;
            }
        }
        ChunkSectionBlockUtil.loadBlockChunk(world, X0, Z0);
        HytalePitWorld pw = new HytalePitWorld(world);
        require(pw.loaded(X0, Z0), "setup", "the test chunk did not load");
        return existing == null ? open(world, store, pw) : close(world, store, pw, existing);
    }

    // ------------------------------------------------------------------ first run

    @Nonnull
    private static String open(@Nonnull World world, @Nonnull PitSiteStore store, @Nonnull HytalePitWorld pw) {
        PitLayout layout = new PitLayout(X0, Z0, TOP_Y);
        for (int x = X0 - 2; x <= X0 + 5; x++) {
            for (int z = Z0 - 2; z <= Z0 + 5; z++) {
                for (int y = TOP_Y - 6; y <= TOP_Y + 3; y++) {
                    require(PitWorld.EMPTY.equals(pw.blockKey(x, y, z)), "setup", "test space is not empty at " + x + "," + y + "," + z);
                }
            }
        }
        buildGround(pw);
        PitRules.Context free = context(List.of(), store.layouts());
        require(PitRules.check(pw, layout, free, null) == PitRules.Refusal.OK, "rules", "natural test ground was refused: "
            + PitRules.check(pw, layout, free, null));
        PitRules.Context plot = context(List.of(new PitRules.DigBox(X0 + 5, Z0, X0 + 9, Z0 + 3)), store.layouts());
        require(PitRules.check(pw, layout, plot, null) == PitRules.Refusal.PLOT, "rules", "a plot two blocks away was not refused");
        pw.set(X0 + 2, layout.y(2), Z0 + 1, "Rock_Stone_Brick", 0);
        PitRules.Refusal built = PitRules.check(pw, layout, free, null);
        pw.set(X0 + 2, layout.y(2), Z0 + 1, GROUND, 0);
        require(built == PitRules.Refusal.BUILT_BLOCK, "rules", "a brick under the ground was not refused: " + built);

        Board board = BoardGenerator.generate(20261124L, BoardGenerator.Size.LARGE);
        PitSite site = new PitSite(CHECK_TOWN, CHECK_OWNER, layout, ExcavationService.nowMinute(world.getEntityStore().getStore()),
            board, PitLifecycle.capture(pw, layout));
        site.setFind("Aetherhaven_Strongbox_Wooden", 1, "uncommon", "Uncommon", false, 0);
        try {
            store.add(site);
        } catch (IOException e) {
            throw new CheckFailed("store", "could not save the pit: " + e);
        }
        PitLifecycle.apply(pw, site, ExcavationIds::key);
        int wrong = mismatches(pw, site);
        require(wrong == 0, "open", wrong + " cells do not match the board after opening");
        require(ExcavationService.protectedCell(world, X0, layout.y(0), Z0, pw.blockKey(X0, layout.y(0), Z0)), "protect",
            "a strata block is not protected");
        require(ExcavationService.protectedCell(world, X0 + 1, layout.y(Board.ABOVE_ROW), Z0 + 1, null), "protect",
            "the empty cell above the pit is not protected against building");
        require(!ExcavationService.protectedCell(world, X0 + 6, layout.y(0), Z0, GROUND), "protect", "ground outside the pit is protected");
        BlockType loam = BlockType.getAssetMap().getAsset(ExcavationIds.LOAM);
        require(loam != null && loam.getGathering() == null, "protect", "strata loam has a Gathering, so tools and explosions could break it");

        // A few strokes, read back after each.
        int strokes = 0;
        int[] columns = {5, 10, 0};
        Tool[] tools = {Tool.ROD, Tool.TROWEL, Tool.TROWEL};
        for (int i = 0; i < columns.length; i++) {
            Board.Stroke stroke = board.stroke(columns[i], tools[i]);
            if (stroke.changed()) {
                strokes++;
                save(store);
                PitLifecycle.apply(pw, site, ExcavationIds::key);
                wrong = mismatches(pw, site);
                require(wrong == 0, "strokes", wrong + " cells wrong after a " + tools[i] + " stroke on column " + columns[i]);
            }
        }
        require(board.probe(5) >= 0 && ExcavationIds.key(board.slot(5, board.topRow(5) - 1)).startsWith("Aetherhaven_Dig_Pennant"),
            "strokes", "the probe left no pennant");
        // Knock out one block by hand: the record wins.
        pw.set(X0 + 3, layout.y(Board.BED_ROW), Z0 + 3, PitWorld.EMPTY, 0);
        int repaired = PitLifecycle.reconcile(pw, site, ExcavationIds::key, ExcavationIds::isPitBlock);
        require(repaired == 1 && mismatches(pw, site) == 0, "reconcile", "repaired " + repaired + " cells, expected 1");
        return "Excavation check: PASS (first run). Pit open at " + X0 + "," + TOP_Y + "," + Z0 + " with " + strokes
            + " strokes on real blocks, every cell read back, refusals for a plot and a brick, one knocked-out cell repaired,"
            + " strata have no Gathering. Restart the server and run it again.";
    }

    // ------------------------------------------------------------------ second run

    @Nonnull
    private static String close(@Nonnull World world, @Nonnull PitSiteStore store, @Nonnull HytalePitWorld pw, @Nonnull PitSite site) {
        int wrong = mismatches(pw, site);
        require(wrong == 0, "restart", wrong + " cells no longer match the saved board after the restart");
        int probes = 0;
        for (int c = 0; c < Board.WIDTH * Board.LENGTH; c++) {
            probes += site.board().probe(c) >= 0 ? 1 : 0;
        }
        require(probes >= 1 && site.board().patience() < Board.START_PATIENCE, "restart", "the board did not come back as it was left");
        BoardSolver.Result played = BoardSolver.play(site.board());
        save(store);
        PitLifecycle.apply(pw, site, ExcavationIds::key);
        require(played.uncovered(), "dig", "the careful player could not uncover the find");
        PitLayout layout = site.layout();
        int anchor = site.board().anchor();
        String findCell = pw.blockKey(layout.x0() + Board.dx(anchor), layout.y(Board.LAYERS - 1), layout.z0() + Board.dz(anchor));
        require(ExcavationIds.FIND.equals(findCell), "dig", "the uncovered find is not standing in the pit: " + findCell);
        ItemStack stack = FindCondition.stack(site.findItemId(), 1, site.board().condition());
        Integer condition = FindCondition.read(stack);
        require(condition != null && condition == site.board().condition(), "lift", "the lifted strongbox lost its condition");
        require(Condition.scalePrice(100, 50) == 60, "price", "a Worn find does not sell for 60 percent");
        site.markLifted();
        save(store);
        PitLifecycle.Restore restored = ExcavationService.fillIn(world, store, site);
        require(restored == PitLifecycle.Restore.DONE, "restore", "the pit was not filled in: " + restored);
        int changed = 0;
        for (PitSite.Original o : site.originals()) {
            if (!String.valueOf(o.key).equals(pw.blockKey(o.x, o.y, o.z))) {
                changed++;
            }
        }
        require(changed == 0, "restore", changed + " cells differ from the ground before the pit");
        require(PLANT.equals(pw.blockKey(X0 + 1, TOP_Y + 1, Z0 + 2)), "restore", "the grass tuft on the patch was not put back");
        for (PitSite s : store.sites()) {
            require(!CHECK_TOWN.equals(s.townId()), "restore", "the pit record is still on disk");
        }
        clearGround(pw);
        return "Excavation check: PASS (second run). The pit came back from disk after the restart with every block as saved;"
            + " a careful dig uncovered the find in " + played.strokes() + " strokes with " + played.patienceLeft()
            + " Patience left; the strongbox kept condition " + condition + " on its stack; the pit filled in with all "
            + site.originals().size() + " original cells and the grass tuft back; the record is gone.";
    }

    // ------------------------------------------------------------------ helpers

    private static void buildGround(@Nonnull PitWorld pw) {
        for (int x = X0 - 1; x <= X0 + 4; x++) {
            for (int z = Z0 - 1; z <= Z0 + 4; z++) {
                for (int y = TOP_Y - 5; y <= TOP_Y; y++) {
                    pw.set(x, y, z, y == TOP_Y ? GRASS : GROUND, 0);
                }
            }
        }
        pw.set(X0 + 1, TOP_Y + 1, Z0 + 2, PLANT, 0);
    }

    private static void clearGround(@Nonnull PitWorld pw) {
        for (int x = X0 - 1; x <= X0 + 4; x++) {
            for (int z = Z0 - 1; z <= Z0 + 4; z++) {
                for (int y = TOP_Y - 5; y <= TOP_Y + 1; y++) {
                    pw.set(x, y, z, PitWorld.EMPTY, 0);
                }
            }
        }
    }

    @Nonnull
    private static PitRules.Context context(@Nonnull List<PitRules.DigBox> plots, @Nonnull List<PitLayout> pits) {
        return new PitRules.Context(plots, X0 + 200, Z0 + 200,
            pits.stream().filter(p -> !(p.x0() == X0 && p.z0() == Z0)).toList(), (x, z) -> 1);
    }

    static int mismatches(@Nonnull PitWorld pw, @Nonnull PitSite site) {
        int wrong = 0;
        for (int[] cell : site.layout().cells()) {
            Slot slot = site.board().slot(cell[3], cell[4]);
            if (!ExcavationIds.key(slot).equals(pw.blockKey(cell[0], cell[1], cell[2]))) {
                wrong++;
            }
        }
        return wrong;
    }

    private static void save(@Nonnull PitSiteStore store) {
        try {
            store.save();
        } catch (IOException e) {
            throw new CheckFailed("store", "could not save: " + e);
        }
    }

    private static void require(boolean ok, @Nonnull String stage, @Nonnull String cause) {
        if (!ok) {
            throw new CheckFailed(stage, cause);
        }
    }

    private static void report(@Nonnull CommandContext ctx, @Nullable String text) {
        String line = text == null ? "Excavation check: FAIL at run: no result" : text;
        ctx.sendMessage(Message.raw(line));
        LOGGER.atInfo().log(line);
    }

    private static final class CheckFailed extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final String stage;

        CheckFailed(@Nonnull String stage, @Nonnull String cause) {
            super(cause);
            this.stage = stage;
        }
    }
}
