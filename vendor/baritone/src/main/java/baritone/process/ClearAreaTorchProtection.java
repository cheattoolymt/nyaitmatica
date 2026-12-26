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

package baritone.process;

import net.minecraft.block.BlockTorch;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;

/** Keeps the support as well as the torch, since breaking either would drop the torch. */
final class ClearAreaTorchProtection {
    private static final EnumFacing[] ATTACHMENTS = {EnumFacing.UP, EnumFacing.NORTH, EnumFacing.SOUTH,
            EnumFacing.WEST, EnumFacing.EAST};

    @FunctionalInterface
    interface BlocksAt {
        IBlockState get(int x, int y, int z);
    }

    private ClearAreaTorchProtection() {}

    static boolean containsTorchOrSupport(int x, int y, int z, IBlockState current, BlocksAt blocks) {
        if (current.getBlock() == Blocks.TORCH) return true;
        if (current.getMaterial().isReplaceable()) return false;
        for (EnumFacing face : ATTACHMENTS) {
            IBlockState neighbor = blocks.get(x + face.getXOffset(), y + face.getYOffset(), z + face.getZOffset());
            if (neighbor.getBlock() == Blocks.TORCH && neighbor.getValue(BlockTorch.FACING) == face) return true;
        }
        return false;
    }
}
