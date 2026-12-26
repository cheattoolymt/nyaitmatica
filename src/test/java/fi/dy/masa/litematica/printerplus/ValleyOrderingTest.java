package fi.dy.masa.litematica.printerplus;

import net.minecraft.util.math.BlockPos;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class ValleyOrderingTest {
    @Test
    public void evaluatesAllStrategiesAndChoosesTheLowestEstimatedCost() {
        ValleyOrdering.Route route = new ValleyOrdering().choose(Arrays.asList(
                cell(0, 4, 0, null, "stone"),
                cell(1, 4, 0, null, "stone"),
                cell(1, 5, 0, new BlockPos(1, 4, 0), "sand"),
                cell(0, 4, 1, null, "blue_wool"),
                cell(1, 4, 1, null, "red_wool")), new BlockPos(0, 4, -2));
        assertEquals(6, route.estimates.size());
        double minimum = route.estimates.values().stream().mapToDouble(Double::doubleValue).min().getAsDouble();
        assertEquals(minimum, route.estimates.get(route.strategy), .00001);
        assertSupportOrder(route.cells);
    }

    @Test
    public void ordersDenseShiftedValleySectionsAtAllThreeFootprints() {
        for (int width : new int[]{16, 32, 128}) {
            int total = 0;
            for (int sx = -32; sx < width - 32; sx += 16) {
                for (int sz = -16; sz < width - 16; sz += 16) {
                    List<ValleyOrdering.Cell> cells = new ArrayList<>();
                    for (int x = sx; x < sx + 16; x++) {
                        for (int z = sz; z < sz + 16; z++) {
                            int height = 4 + Math.floorMod(z + x * 2, 4);
                            for (int y = 4; y <= height; y++) {
                                cells.add(cell(x, y, z, y == 4 ? null : new BlockPos(x, y-1, z),
                                        y == height ? "sand@0" : "stone@0"));
                            }
                        }
                    }
                    ValleyOrdering.Route route = new ValleyOrdering().choose(cells, new BlockPos(sx, 4, sz));
                    assertEquals(cells.size(), route.cells.size());
                    assertSupportOrder(route.cells);
                    total += cells.size();
                }
            }
            assertEquals(width * width * 5 / 2, total);
        }
    }

    @Test
    public void preservesUnknownSupportAndDoesNotDropCyclicPlacements() {
        BlockPos first = new BlockPos(1, 4, 1);
        BlockPos second = new BlockPos(2, 4, 1);
        List<ValleyOrdering.Cell> cells = Arrays.asList(cell(1, 4, 1, second, "torch"),
                cell(2, 4, 1, first, "ladder"), cell(7, 5, 3, new BlockPos(7, 4, 3), "sand"));
        ValleyOrdering.Route route = new ValleyOrdering().choose(cells, BlockPos.ORIGIN);
        assertEquals(3, route.cells.size());
        assertEquals(3, new HashSet<>(route.cells).size());
        assertEquals(new BlockPos(7, 5, 3), route.cells.get(0).position);
    }

    private static ValleyOrdering.Cell cell(int x, int y, int z, BlockPos support, String material) {
        return new ValleyOrdering.Cell(new BlockPos(x, y, z), support, material, y, Math.floorMod(x-z, 3));
    }

    private static void assertSupportOrder(List<ValleyOrdering.Cell> route) {
        Set<BlockPos> done = new HashSet<>();
        for (ValleyOrdering.Cell cell : route) {
            if (cell.support != null) assertTrue("support before " + cell.position, done.contains(cell.support));
            assertTrue("duplicate " + cell.position, done.add(cell.position));
        }
    }
}
