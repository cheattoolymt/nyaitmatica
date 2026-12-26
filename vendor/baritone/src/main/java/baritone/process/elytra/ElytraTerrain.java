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


import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.profiler.Profiler;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderHell;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkGeneratorHell;
import net.minecraft.world.storage.SaveHandlerMP;
import net.minecraft.world.storage.WorldInfo;

import java.util.BitSet;

final class ElytraTerrain {

    private static final IBlockState AIR = Blocks.AIR.getDefaultState();

    private final ChunkGeneratorHell generator;

    ElytraTerrain(long seed) {
        World world = new PredictionWorld(seed);
        this.generator = new ChunkGeneratorHell(world, false, seed);
    }

    BitSet predict(int chunkX, int chunkZ) {
        return snapshot(generator.generateChunk(chunkX, chunkZ));
    }

    static BitSet snapshot(Chunk chunk) {
        BitSet solid = new BitSet(16 * 128 * 16);
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        for (int section = 0; section < 8; section++) {
            ExtendedBlockStorage storage = sections[section];
            if (storage == null || storage.isEmpty()) {
                continue;
            }
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (storage.get(x, y, z) != AIR) {
                            solid.set(index(x, section * 16 + y, z));
                        }
                    }
                }
            }
        }
        return solid;
    }

    static int index(int x, int y, int z) {
        return (y << 8) | ((z & 15) << 4) | (x & 15);
    }

    // Chunk generation needs a World for biome and seed lookups. This world has no save or live chunks.
    private static final class PredictionWorld extends World {
        private PredictionWorld(long seed) {
            super(new SaveHandlerMP(), new WorldInfo(
                    new WorldSettings(seed, GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                    "Baritone Elytra terrain prediction"), new WorldProviderHell(), new Profiler(), false);
            this.provider.setWorld(this);
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            throw new UnsupportedOperationException("Elytra terrain prediction has no live chunks");
        }

        @Override
        protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
            return false;
        }
    }
}
