/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.process.elytra;


import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

final class ElytraRouteFinder {

    private static final int SEGMENT_LENGTH = 1024;
    private static final int MAX_EXPANSIONS = 120_000;
    private static final int LONG_STEP = 8;
    private static final int[][] LONG_DIRECTIONS = {
            {-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}
    };

    interface Occupancy {
        boolean isSolid(int x, int y, int z);
    }

    static final class Route {
        final List<BlockPos> points;
        final boolean finished;

        private Route(Node end, boolean finished) {
            this.points = new ArrayList<>();
            for (Node node = end; node != null; node = node.parent) {
                points.add(node.position);
            }
            Collections.reverse(points);
            this.finished = finished;
        }
    }

    private final Occupancy occupancy;

    ElytraRouteFinder(Occupancy occupancy) {
        this.occupancy = occupancy;
    }

    Route find(BlockPos source, BlockPos destination, long timeoutNanos, BooleanSupplier cancelled) {
        checkCancelled(cancelled);
        final long started = System.nanoTime();
        final BlockPos start = nearestAir(source);
        if (start == null) {
            throw new PathCalculationException("No open Elytra starting position");
        }

        final double initialDistance = distance(start, destination);
        final BlockPos goal = initialDistance <= SEGMENT_LENGTH ? nearestAir(destination) : null;
        // A distant or wholly blocked goal can still be approached with a partial segment.
        return search(start, goal == null ? destination : goal, goal != null, started, timeoutNanos, cancelled);
    }

    private Route search(BlockPos start, BlockPos target, boolean canFinish, long started,
                         long timeoutNanos, BooleanSupplier cancelled) {
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator
                .comparingDouble((Node node) -> node.cost + 1.15 * node.remaining)
                .thenComparingDouble(node -> node.remaining));
        Long2ObjectOpenHashMap<Node> bestAt = new Long2ObjectOpenHashMap<>();
        Node first = new Node(start, null, 0, distance(start, target));
        Node closest = first;
        open.add(first);
        bestAt.put(start.toLong(), first);

        int expanded = 0;
        while (!open.isEmpty() && expanded < MAX_EXPANSIONS && System.nanoTime() - started < timeoutNanos) {
            checkCancelled(cancelled);
            Node node = open.remove();
            if (bestAt.get(node.position.toLong()) != node) {
                continue;
            }
            expanded++;
            if (canFinish && node.remaining == 0) {
                return new Route(node, true);
            }
            if (node.remaining < closest.remaining) {
                closest = node;
            }
            if (node.position.distanceSq(start) >= SEGMENT_LENGTH * SEGMENT_LENGTH) {
                if (closest != first) {
                    return new Route(closest, false);
                }
                continue;
            }
            if (canFinish && node.remaining <= LONG_STEP && clear(node.position, target)) {
                return new Route(new Node(target, node, node.cost + node.remaining, 0), true);
            }

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        if ((dx | dy | dz) != 0) {
                            addNeighbor(node, dx, dy, dz, target, open, bestAt);
                        }
                    }
                }
            }
            for (int[] direction : LONG_DIRECTIONS) {
                addNeighbor(node, direction[0] * LONG_STEP, direction[1] * LONG_STEP, direction[2] * LONG_STEP,
                        target, open, bestAt);
            }
        }

        checkCancelled(cancelled);
        if (closest != first) {
            return new Route(closest, false);
        }
        throw new PathCalculationException("No Elytra path found");
    }

    private void addNeighbor(Node parent, int dx, int dy, int dz, BlockPos target,
                             PriorityQueue<Node> open, Long2ObjectOpenHashMap<Node> bestAt) {
        BlockPos next = parent.position.add(dx, dy, dz);
        if (next.getY() < 0 || next.getY() > 127) {
            return;
        }
        long key = next.toLong();
        double cost = parent.cost + Math.sqrt(dx * dx + dy * dy + dz * dz);
        Node previous = bestAt.get(key);
        if ((previous != null && previous.cost <= cost) || !clear(parent.position, next)) {
            return;
        }
        Node candidate = new Node(next, parent, cost, distance(next, target));
        bestAt.put(key, candidate);
        open.add(candidate);
    }

    private BlockPos nearestAir(BlockPos position) {
        if (position.getY() >= 0 && position.getY() < 128
                && !occupancy.isSolid(position.getX(), position.getY(), position.getZ())) {
            return position;
        }
        BlockPos closest = null;
        int bestDistance = 3 * 3 + 1;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    int distance = dx * dx + dy * dy + dz * dz;
                    int y = position.getY() + dy;
                    if (distance > 0 && distance < bestDistance && y >= 0 && y < 128
                            && !occupancy.isSolid(position.getX() + dx, y, position.getZ() + dz)) {
                        closest = position.add(dx, dy, dz);
                        bestDistance = distance;
                    }
                }
            }
        }
        return closest;
    }

    private boolean clear(BlockPos from, BlockPos to) {
        return firstHit(occupancy, from.getX() + 0.5, from.getY() + 0.5, from.getZ() + 0.5,
                to.getX() + 0.5, to.getY() + 0.5, to.getZ() + 0.5) == Double.POSITIVE_INFINITY;
    }

    private static double distance(BlockPos from, BlockPos to) {
        return Math.sqrt(from.distanceSq(to));
    }

    private static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Elytra route cancelled");
        }
    }

    /**
     * Returns the first collision as a fraction of the ray, or positive infinity for a clear ray.
     * When several block faces are crossed at once, every block touching that edge is checked.
     */
    static double firstHit(Occupancy occupancy, double startX, double startY, double startZ,
                           double endX, double endY, double endZ) {
        if (!Double.isFinite(startX) || !Double.isFinite(startY) || !Double.isFinite(startZ)
                || !Double.isFinite(endX) || !Double.isFinite(endY) || !Double.isFinite(endZ)) {
            return 0;
        }
        int x = (int) Math.floor(startX);
        int y = (int) Math.floor(startY);
        int z = (int) Math.floor(startZ);
        if (occupancy.isSolid(x, y, z)) {
            return 0;
        }
        double dx = endX - startX;
        double dy = endY - startY;
        double dz = endZ - startZ;
        int stepX = dx > 0 ? 1 : dx < 0 ? -1 : 0;
        int stepY = dy > 0 ? 1 : dy < 0 ? -1 : 0;
        int stepZ = dz > 0 ? 1 : dz < 0 ? -1 : 0;
        double strideX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dx);
        double strideY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dy);
        double strideZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dz);
        double nextX = crossing(startX, x, stepX, strideX);
        double nextY = crossing(startY, y, stepY, strideY);
        double nextZ = crossing(startZ, z, stepZ, strideZ);

        while (true) {
            double fraction = Math.min(nextX, Math.min(nextY, nextZ));
            if (fraction > 1) {
                return Double.POSITIVE_INFINITY;
            }
            int axes = (nextX - fraction <= 1e-12 ? 1 : 0)
                    | (nextY - fraction <= 1e-12 ? 2 : 0)
                    | (nextZ - fraction <= 1e-12 ? 4 : 0);
            for (int mask = axes; mask != 0; mask = (mask - 1) & axes) {
                if (occupancy.isSolid(x + ((mask & 1) != 0 ? stepX : 0),
                        y + ((mask & 2) != 0 ? stepY : 0), z + ((mask & 4) != 0 ? stepZ : 0))) {
                    return fraction;
                }
            }
            if ((axes & 1) != 0) {
                x += stepX;
                nextX += strideX;
            }
            if ((axes & 2) != 0) {
                y += stepY;
                nextY += strideY;
            }
            if ((axes & 4) != 0) {
                z += stepZ;
                nextZ += strideZ;
            }
        }
    }

    private static double crossing(double start, int block, int step, double stride) {
        if (step == 0) {
            return Double.POSITIVE_INFINITY;
        }
        return (step > 0 ? block + 1 - start : start - block) * stride;
    }

    private static final class Node {
        private final BlockPos position;
        private final Node parent;
        private final double cost;
        private final double remaining;

        private Node(BlockPos position, Node parent, double cost, double remaining) {
            this.position = position;
            this.parent = parent;
            this.cost = cost;
            this.remaining = remaining;
        }
    }
}
