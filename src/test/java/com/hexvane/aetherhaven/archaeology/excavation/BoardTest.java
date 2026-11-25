package com.hexvane.aetherhaven.archaeology.excavation;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.hexvane.aetherhaven.archaeology.excavation.core.Board;
import com.hexvane.aetherhaven.archaeology.excavation.core.BoardGenerator;
import com.hexvane.aetherhaven.archaeology.excavation.core.BoardSolver;
import com.hexvane.aetherhaven.archaeology.excavation.core.Condition;
import com.hexvane.aetherhaven.archaeology.excavation.core.Material;
import com.hexvane.aetherhaven.archaeology.excavation.core.Slot;
import com.hexvane.aetherhaven.archaeology.excavation.core.Tool;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class BoardTest {
    /** Every column loam, loam, clay; one find cell at column 5 (dx 1, dz 1) under loam and roots. */
    static Board simple() {
        List<List<Material>> columns = new ArrayList<>();
        for (int c = 0; c < 16; c++) {
            columns.add(c == 5
                ? List.of(Material.LOAM, Material.ROOTS, Material.CRUST, Material.ENCRUSTED)
                : List.of(Material.LOAM, Material.LOAM, Material.CLAY));
        }
        return new Board(columns, List.of(5), Board.START_PATIENCE, Board.START_PROBES);
    }

    @Test void theTrowelTakesTwoLayersForOnePatience() {
        Board b = simple();
        Board.Stroke s = b.stroke(0, Tool.TROWEL);
        assertEquals(Board.Outcome.REMOVED, s.outcome());
        assertEquals(2, s.layers());
        assertEquals(23, b.patience());
        assertEquals(Material.CLAY, b.top(0));
        // The cells above are air, the clay is in the bottom row.
        assertEquals(Slot.AIR, b.slot(0, 0));
        assertEquals(Slot.AIR, b.slot(0, 1));
        assertEquals(Slot.CLAY, b.slot(0, 2));
        assertEquals(Slot.BED, b.slot(0, Board.BED_ROW));
    }

    @Test void theTrowelStopsAtRootsAndTakesThemOneAtATime() {
        Board b = simple();
        assertEquals(1, b.stroke(5, Tool.TROWEL).layers(), "loam, then it stops before the roots");
        assertEquals(Material.ROOTS, b.top(5));
        assertEquals(Board.Outcome.WRONG_TOOL, b.stroke(5, Tool.BRUSH).outcome(), "the brush cannot cut roots");
        assertEquals(23, b.patience(), "a wrong tool spends nothing");
        assertEquals(1, b.stroke(5, Tool.TROWEL).layers());
        assertEquals(Material.CRUST, b.top(5));
    }

    @Test void troweLingThroughCrustScratchesTheFindAndTheBrushNeverDoes() {
        Board b = simple();
        b.stroke(5, Tool.TROWEL);
        b.stroke(5, Tool.TROWEL);
        Board.Stroke scratch = b.stroke(5, Tool.TROWEL);
        assertEquals(Condition.TROWEL_SCRATCH, scratch.conditionLost());
        assertEquals(85, b.condition());
        assertEquals(Material.ENCRUSTED, b.top(5));
        assertEquals(Board.Outcome.WRONG_TOOL, b.stroke(5, Tool.TROWEL).outcome(), "the trowel will not touch the encrusted find");
        Board.Stroke last = b.stroke(5, Tool.BRUSH);
        assertEquals(Board.Outcome.UNCOVERED, last.outcome());
        assertEquals(0, last.conditionLost());
        assertTrue(b.uncovered());
        assertEquals(Slot.FIND, b.slot(5, Board.LAYERS - 1));

        Board careful = simple();
        careful.stroke(5, Tool.TROWEL);
        careful.stroke(5, Tool.TROWEL);
        careful.stroke(5, Tool.BRUSH);
        assertEquals(Slot.ENCRUSTED, careful.slot(5, Board.LAYERS - 1), "brushing the crust shows the encrusted find in place");
        careful.stroke(5, Tool.BRUSH);
        assertEquals(Condition.PERFECT, careful.condition());
    }

    @Test void theRodReadsDistanceLeavesAPennantAndCostsNoPatience() {
        Board b = simple();
        assertEquals(0, b.stroke(5, Tool.ROD).reading());
        assertEquals(1, b.stroke(0, Tool.ROD).reading());
        assertEquals(2, b.stroke(3, Tool.ROD).reading());
        assertEquals(Board.Outcome.NO_PROBES, b.stroke(15, Tool.ROD).outcome());
        assertEquals(Board.START_PATIENCE, b.patience());
        assertEquals(Board.Outcome.PROBED_AGAIN, b.stroke(0, Tool.ROD).outcome(), "an old reading is free");
        assertEquals(Slot.PENNANT_EMBER, b.slot(5, Board.ABOVE_ROW));
        assertEquals(Slot.PENNANT_BRICK, b.slot(0, Board.ABOVE_ROW));
        assertEquals(Slot.PENNANT_RUST, b.slot(3, Board.ABOVE_ROW));
        b.stroke(0, Tool.TROWEL);
        assertEquals(Slot.PENNANT_BRICK, b.slot(0, 1), "the pennant moves down with the column");
        assertEquals(Slot.AIR, b.slot(0, Board.ABOVE_ROW));
        assertEquals(3, Board.steps(0, 15));
        assertEquals(Slot.PENNANT_SLATE, Slot.pennant(3));
    }

    @Test void runningOutOfPatienceNeverLosesTheFind() {
        Board b = simple();
        // Brush every column except the find's until the Patience is gone.
        for (int c = 0; c < 16 && b.patience() > 0; c++) {
            while (c != 5 && b.top(c) != null && b.patience() > 0) {
                b.stroke(c, Tool.BRUSH);
            }
        }
        assertEquals(0, b.patience());
        assertTrue(b.tired());
        assertEquals(Board.Outcome.TIRED, b.stroke(5, Tool.TROWEL).outcome());
        int lost = b.pryLoose();
        assertTrue(b.uncovered());
        assertEquals(Condition.PRIED_BLIND_CAP, b.condition(), "no cell was uncovered, so it comes out Worn at best");
        assertEquals(100 - Condition.PRIED_BLIND_CAP, lost);
        assertEquals(Condition.Grade.WORN, Condition.grade(b.condition()));
    }

    @Test void prying_loses_ten_for_every_covered_cell() {
        List<List<Material>> columns = new ArrayList<>();
        for (int c = 0; c < 16; c++) {
            columns.add(c == 5 || c == 6
                ? List.of(Material.LOAM, Material.LOAM, Material.CRUST, Material.ENCRUSTED)
                : List.of(Material.LOAM, Material.LOAM, Material.CLAY));
        }
        Board b = new Board(columns, List.of(5, 6), 5, 0);
        b.stroke(5, Tool.TROWEL);
        b.stroke(5, Tool.BRUSH);
        b.stroke(5, Tool.BRUSH);
        b.stroke(0, Tool.BRUSH);
        b.stroke(0, Tool.BRUSH);
        assertTrue(b.tired());
        assertEquals(10, b.pryLoose());
        assertEquals(90, b.condition());
    }

    @Test void aBoardSurvivesGsonExactly() {
        Board b = BoardGenerator.generate(42L, BoardGenerator.Size.LARGE);
        b.stroke(5, Tool.ROD);
        b.stroke(0, Tool.TROWEL);
        Gson gson = new Gson();
        Board back = gson.fromJson(gson.toJson(b), Board.class);
        for (int c = 0; c < 16; c++) {
            for (int row = Board.ABOVE_ROW; row <= Board.BED_ROW; row++) {
                assertEquals(b.slot(c, row), back.slot(c, row), "column " + c + " row " + row);
            }
        }
        assertEquals(b.patience(), back.patience());
        assertEquals(b.probesLeft(), back.probesLeft());
        assertEquals(b.condition(), back.condition());
        // And the game goes on the same way on both.
        assertEquals(BoardSolver.play(b.copy()), BoardSolver.play(back.copy()));
    }

    @Test void aLiftedFindNoLongerStandsInThePit() {
        Board b = simple();
        b.stroke(5, Tool.TROWEL);
        b.stroke(5, Tool.TROWEL);
        b.stroke(5, Tool.BRUSH);
        b.stroke(5, Tool.BRUSH);
        assertEquals(Slot.FIND, b.slot(5, Board.LAYERS - 1));
        b.markLifted();
        assertEquals(Slot.AIR, b.slot(5, Board.LAYERS - 1), "the stand-in block goes with the find");
        assertEquals(Slot.BED, b.slot(5, Board.BED_ROW), "the pit stays open as it was dug");
        assertTrue(new Gson().fromJson(new Gson().toJson(b), Board.class).lifted());
    }

    @Test void aReturnedFindKeepsItsCondition() {
        Board b = simple();
        b.startCondition(55);
        assertEquals(55, b.condition());
        b.startCondition(500);
        assertEquals(100, b.condition());
    }
}
