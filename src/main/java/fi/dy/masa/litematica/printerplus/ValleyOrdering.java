package fi.dy.masa.litematica.printerplus;

import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** Estimates several orders within one bounded construction section. */
final class ValleyOrdering {
    enum Strategy { LAYER, REGION, SERPENTINE, MATERIAL, SUPPORT, HEIGHT }

    static final class Cell {
        final BlockPos position;
        final BlockPos support;
        final String material;
        final int columnHeight;
        final int edgeGrade;

        Cell(BlockPos position, BlockPos support, String material, int columnHeight, int edgeGrade) {
            this.position = position;
            this.support = support;
            this.material = material;
            this.columnHeight = columnHeight;
            this.edgeGrade = edgeGrade;
        }
    }

    static final class Route {
        final Strategy strategy;
        final List<Cell> cells;
        final Map<Strategy, Double> estimates;

        Route(Strategy strategy, List<Cell> cells, Map<Strategy, Double> estimates) {
            this.strategy = strategy;
            this.cells = cells;
            this.estimates = estimates;
        }
    }

    Route choose(List<Cell> cells, BlockPos origin) {
        Map<BlockPos, Cell> byPosition = new HashMap<>();
        Map<String, Integer> counts = new HashMap<>();
        Map<BlockPos, List<Cell>> dependents = new HashMap<>();
        for (Cell cell : cells) {
            byPosition.put(cell.position, cell);
            counts.merge(cell.material, 1, Integer::sum);
            if (cell.support != null) dependents.computeIfAbsent(cell.support, key -> new ArrayList<>(2)).add(cell);
        }
        Comparator<Cell> rows = Comparator.comparingInt((Cell c) -> c.position.getZ()).thenComparingInt(c ->
                (c.position.getZ() & 1) == 0 ? c.position.getX() : -c.position.getX());
        Comparator<Cell> low = Comparator.comparingInt(c -> c.position.getY());
        Map<Strategy, Comparator<Cell>> orders = new EnumMap<>(Strategy.class);
        orders.put(Strategy.LAYER, low.thenComparing(rows));
        orders.put(Strategy.REGION, Comparator.comparingInt((Cell c) -> c.position.getX() >> 2)
                .thenComparingInt(c -> c.position.getZ() >> 2).thenComparing(low).thenComparing(rows));
        orders.put(Strategy.SERPENTINE, rows.thenComparing(low));
        orders.put(Strategy.MATERIAL, Comparator.comparingInt((Cell c) -> -counts.get(c.material))
                .thenComparing(c -> c.material).thenComparing(low).thenComparing(rows));
        orders.put(Strategy.SUPPORT, Comparator.comparing((Cell c) -> !dependents.containsKey(c.position))
                .thenComparing(low).thenComparing(rows));
        orders.put(Strategy.HEIGHT, Comparator.comparingInt((Cell c) -> Math.abs(c.columnHeight - origin.getY()))
                .thenComparingInt(c -> c.edgeGrade).thenComparing(rows).thenComparing(low));
        Map<Strategy, Double> estimates = new EnumMap<>(Strategy.class);
        Strategy selected = null;
        double best = Double.POSITIVE_INFINITY;
        List<Cell> route = null;
        for (Strategy candidate : Strategy.values()) {
            List<Cell> order = ordered(cells, byPosition, dependents, orders.get(candidate));
            double cost = estimate(order, origin);
            estimates.put(candidate, cost);
            if (cost < best) {
                selected = candidate;
                best = cost;
                route = order;
            }
        }
        return new Route(selected, route, estimates);
    }

    private List<Cell> ordered(List<Cell> cells, Map<BlockPos, Cell> byPosition, Map<BlockPos, List<Cell>> dependents,
                               Comparator<Cell> comparator) {
        PriorityQueue<Cell> ready = new PriorityQueue<>(comparator);
        for (Cell cell : cells) {
            if (!byPosition.containsKey(cell.support)) ready.add(cell);
        }
        List<Cell> ordered = new ArrayList<>(cells.size());
        while (!ready.isEmpty()) {
            Cell cell = ready.remove();
            ordered.add(cell);
            List<Cell> after = dependents.get(cell.position);
            if (after != null) ready.addAll(after);
        }
        // Cyclic attachments cannot prove support from the plan. Retain them for the live checks.
        if (ordered.size() != cells.size()) {
            List<Cell> blocked = new ArrayList<>(cells);
            blocked.removeAll(ordered);
            blocked.sort(comparator);
            ordered.addAll(blocked);
        }
        return ordered;
    }

    private double estimate(List<Cell> order, BlockPos origin) {
        double cost = 0;
        String material = null;
        BlockPos previous = origin;
        for (Cell cell : order) {
            BlockPos pos = cell.position;
            cost += Math.hypot((double) previous.getX() - pos.getX(), (double) previous.getZ() - pos.getZ());
            cost += 2.5 * Math.abs(previous.getY() - pos.getY());
            if (material != null && !material.equals(cell.material)) cost += 1.25;
            material = cell.material;
            previous = pos;
        }
        return cost;
    }
}
