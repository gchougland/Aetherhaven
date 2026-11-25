package com.hexvane.aetherhaven.archaeology.excavation;

import static org.junit.jupiter.api.Assertions.*;

import com.hexvane.aetherhaven.archaeology.excavation.core.Board;
import com.hexvane.aetherhaven.archaeology.excavation.core.BoardGenerator;
import com.hexvane.aetherhaven.archaeology.excavation.core.BoardSolver;
import com.hexvane.aetherhaven.archaeology.excavation.core.Condition;
import com.hexvane.aetherhaven.archaeology.excavation.core.Material;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("curiosities")
class BoardGeneratorTest {
    static final int SEEDS = 2000;

    @Test void sameSeedSameBoard() {
        for (BoardGenerator.Size size : BoardGenerator.Size.values()) {
            Board a = BoardGenerator.generate(777L, size);
            Board b = BoardGenerator.generate(777L, size);
            assertEquals(a.findCells(), b.findCells());
            for (int c = 0; c < 16; c++) {
                assertEquals(a.layers(c), b.layers(c));
            }
        }
    }

    @Test void everyBoardIsClearedCarefullyWithAThirdOfThePatienceToSpare() {
        int need = (int) Math.ceil(Board.START_PATIENCE * BoardGenerator.MIN_PATIENCE_LEFT);
        for (BoardGenerator.Size size : BoardGenerator.Size.values()) {
            int worst = Integer.MAX_VALUE;
            for (long seed = 0; seed < SEEDS; seed++) {
                Board board = BoardGenerator.generate(seed, size);
                BoardSolver.Result r = BoardSolver.play(board.copy());
                assertTrue(r.uncovered(), size + " seed " + seed);
                assertEquals(Condition.PERFECT, r.condition(), size + " seed " + seed);
                assertTrue(r.patienceLeft() >= need, size + " seed " + seed + " left " + r.patienceLeft());
                worst = Math.min(worst, r.patienceLeft());
            }
            assertTrue(worst >= need, size + " worst " + worst);
        }
    }

    @Test void findsGrowWithRarityAndBigOnesStayOffTheCorners() {
        for (long seed = 0; seed < 500; seed++) {
            assertEquals(1, BoardGenerator.generate(seed, BoardGenerator.Size.SMALL).findCells().size());
            assertEquals(2, BoardGenerator.generate(seed, BoardGenerator.Size.MEDIUM).findCells().size());
            Board large = BoardGenerator.generate(seed, BoardGenerator.Size.LARGE);
            assertEquals(3, large.findCells().size());
            for (int cell : large.findCells()) {
                assertFalse(cell == 0 || cell == 3 || cell == 12 || cell == 15, "seed " + seed + " corner " + cell);
            }
        }
        assertEquals(BoardGenerator.Size.LARGE, BoardGenerator.Size.forFind(true, "Rare"));
        assertEquals(BoardGenerator.Size.SMALL, BoardGenerator.Size.forFind(false, "Common"));
        assertEquals(BoardGenerator.Size.MEDIUM, BoardGenerator.Size.forFind(false, "Uncommon"));
    }

    @Test void everyFindCellEndsInCrustThenTheEncrustedFind() {
        for (long seed = 0; seed < 200; seed++) {
            Board b = BoardGenerator.generate(seed, BoardGenerator.Size.LARGE);
            for (int c = 0; c < 16; c++) {
                var layers = b.layers(c);
                if (b.isFindCell(c)) {
                    assertEquals(Material.CRUST, layers.get(Board.LAYERS - 1));
                    assertEquals(Material.ENCRUSTED, layers.get(Board.LAYERS));
                } else {
                    assertEquals(Board.LAYERS, layers.size());
                    assertFalse(layers.contains(Material.CRUST));
                }
            }
        }
    }
}
