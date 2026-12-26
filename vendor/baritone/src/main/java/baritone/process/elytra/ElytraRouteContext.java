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


import baritone.Baritone;
import baritone.api.event.events.BlockChangeEvent;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.Chunk;

import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class ElytraRouteContext {

    private final long seed;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ConcurrentHashMap<Long, BitSet> chunks = new ConcurrentHashMap<>();
    private final Set<CompletableFuture<UnpackedSegment>> pendingPaths = new HashSet<>();
    private volatile boolean closed;
    // The terrain generator belongs exclusively to the worker.
    private ElytraTerrain terrain;

    public ElytraRouteContext(long seed) {
        this.seed = seed;
    }

    public void queueCacheCulling(int chunkX, int chunkZ, int maxDistanceBlocks) {
        final long maxDistanceSq = (long) maxDistanceBlocks * maxDistanceBlocks;
        submit(() -> chunks.keySet().removeIf(key -> {
            long dx = ((long) (int) (long) key - chunkX) * 16;
            long dz = ((long) (int) (key >>> 32) - chunkZ) * 16;
            return dx * dx + dz * dz > maxDistanceSq;
        }));
    }

    public void queueForPacking(Chunk chunk) {
        SoftReference<Chunk> reference = new SoftReference<>(chunk);
        submit(() -> {
            Chunk current = reference.get();
            if (current != null) {
                storeChunk(current.x, current.z, ElytraTerrain.snapshot(current));
            }
        });
    }

    public void queueBlockUpdate(BlockChangeEvent event) {
        submit(() -> {
            ChunkPos pos = event.getChunkPos();
            BitSet previous = chunks.get(ChunkPos.asLong(pos.x, pos.z));
            if (previous == null) {
                return;
            }
            BitSet updated = (BitSet) previous.clone();
            event.getBlocks().forEach(pair -> {
                BlockPos block = pair.first();
                if (inNetherHeight(block.getY())) {
                    updated.set(ElytraTerrain.index(block.getX(), block.getY(), block.getZ()),
                            pair.second() != Blocks.AIR.getDefaultState());
                }
            });
            storeChunk(pos.x, pos.z, updated);
        });
    }

    public CompletableFuture<UnpackedSegment> pathFindAsync(BlockPos source, BlockPos destination) {
        return pathFindAsync(source, destination, Baritone.settings().elytraPredictTerrain.value);
    }

    synchronized CompletableFuture<UnpackedSegment> pathFindAsync(BlockPos source, BlockPos destination, boolean predict) {
        CompletableFuture<UnpackedSegment> future = new CompletableFuture<>();
        if (closed) {
            future.cancel(false);
            return future;
        }
        pendingPaths.add(future);
        future.whenComplete((value, failure) -> {
            synchronized (this) {
                pendingPaths.remove(future);
            }
        });
        submit(() -> {
            try {
                ElytraRouteFinder.Route route = new ElytraRouteFinder(new SearchOccupancy(predict))
                        .find(source, destination, TimeUnit.SECONDS.toNanos(10),
                                () -> closed || future.isCancelled());
                future.complete(new UnpackedSegment(route.points.stream().map(BetterBlockPos::new), route.finished));
            } catch (Throwable failure) {
                future.completeExceptionally(failure);
            }
        });
        return future;
    }

    private synchronized void submit(Runnable work) {
        if (!closed) {
            executor.execute(work);
        }
    }

    private synchronized void storeChunk(int chunkX, int chunkZ, BitSet snapshot) {
        if (!closed) {
            chunks.put(ChunkPos.asLong(chunkX, chunkZ), snapshot);
        }
    }

    public void destroy() {
        List<CompletableFuture<UnpackedSegment>> pending;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            executor.shutdownNow();
            chunks.clear();
            pending = new ArrayList<>(pendingPaths);
        }
        pending.forEach(path -> path.cancel(false));
    }

    public boolean isClosed() {
        return closed;
    }

    public long getSeed() {
        return seed;
    }

    private BitSet chunk(int x, int z) {
        return chunks.get(ChunkPos.asLong(x, z));
    }

    // The flight simulator treats an unpacked chunk as air, as planning does with prediction off.
    public boolean isSolid(int x, int y, int z) {
        return cachedSolid(x, y, z, false);
    }

    private boolean cachedSolid(int x, int y, int z, boolean missingIsSolid) {
        if (!inNetherHeight(y)) {
            return false;
        }
        BitSet snapshot = chunk(x >> 4, z >> 4);
        return snapshot == null ? missingIsSolid : snapshot.get(ElytraTerrain.index(x, y, z));
    }

    public boolean raytrace(Vec3d start, Vec3d end) {
        return visible(start.x, start.y, start.z, end.x, end.y, end.z);
    }

    private boolean visible(double startX, double startY, double startZ,
                            double endX, double endY, double endZ) {
        return ElytraRouteFinder.firstHit((x, y, z) -> cachedSolid(x, y, z, true),
                startX, startY, startZ, endX, endY, endZ) == Double.POSITIVE_INFINITY;
    }

    public boolean raytrace(int count, double[] source, double[] destination, int visibility) {
        for (int i = 0; i < count * 3; i += 3) {
            boolean visible = visible(source[i], source[i + 1], source[i + 2],
                    destination[i], destination[i + 1], destination[i + 2]);
            if (visibility == Visibility.ALL && !visible) {
                return false;
            }
            if (visibility != Visibility.ALL && visible) {
                return visibility == Visibility.ANY;
            }
        }
        return visibility != Visibility.ANY;
    }

    private static boolean inNetherHeight(int y) {
        return y >= 0 && y < 128;
    }

    public static final class Visibility {
        public static final int ALL = 0;
        public static final int NONE = 1;
        public static final int ANY = 2;

        private Visibility() {}
    }

    private final class SearchOccupancy implements ElytraRouteFinder.Occupancy {
        private final boolean predict;
        private int chunkX = Integer.MIN_VALUE;
        private int chunkZ = Integer.MIN_VALUE;
        private BitSet snapshot;

        private SearchOccupancy(boolean predict) {
            this.predict = predict;
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            if (!inNetherHeight(y)) {
                return false;
            }
            int nextX = x >> 4;
            int nextZ = z >> 4;
            if (nextX != chunkX || nextZ != chunkZ) {
                chunkX = nextX;
                chunkZ = nextZ;
                snapshot = chunk(nextX, nextZ);
                if (snapshot == null && predict && !closed) {
                    if (terrain == null) {
                        terrain = new ElytraTerrain(seed);
                    }
                    snapshot = terrain.predict(nextX, nextZ);
                    storeChunk(nextX, nextZ, snapshot);
                }
            }
            return snapshot != null && snapshot.get(ElytraTerrain.index(x, y, z));
        }
    }
}
