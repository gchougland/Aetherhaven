package com.hexvane.aetherhaven.construction.assembly;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.hexvane.aetherhaven.construction.ConstructionPasteOps.PendingBlock;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3i;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The finishing pass of a plot leaves the cells it was told to keep (an outpost's raised standard) unwritten. */
@Tag("town")
class CompletionKeepCellsTest {
    @Test
    void keptWorldCellsAreLeftOutOfTheFinishingPassAndOtherPlotsAreUntouched() {
        UUID plot = UUID.randomUUID();
        Vector3i anchor = new Vector3i(100, 64, -20);
        List<PendingBlock> cells = List.of(
            new PendingBlock(0, 0, 0, 5, null, 0, 0, 0, 0, 0),
            new PendingBlock(1, 0, 2, 5, null, 0, 0, 0, 0, 0),
            new PendingBlock(1, 1, 2, 5, null, 0, 0, 0, 0, 0));
        assertSame(cells, PlotAssemblyService.withoutKeptCells(plot, anchor, cells), "nothing kept: the list itself");
        PlotAssemblyService.setCompletionKeepCells(plot, List.of(new int[] {101, 64, -18}, new int[] {101, 65, -18}));
        try {
            List<PendingBlock> left = PlotAssemblyService.withoutKeptCells(plot, anchor, cells);
            assertEquals(1, left.size());
            assertSame(cells.get(0), left.get(0));
            assertSame(cells, PlotAssemblyService.withoutKeptCells(UUID.randomUUID(), anchor, cells), "another plot");
        } finally {
            PlotAssemblyService.setCompletionKeepCells(plot, null);
        }
        assertSame(cells, PlotAssemblyService.withoutKeptCells(plot, anchor, cells));
    }
}
