package fi.dy.masa.litematica.printerplus;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.printer.PrinterSchematic;
import fi.dy.masa.malilib.config.values.LayerMode;
import net.minecraft.block.BlockTorch;
import net.minecraft.client.Minecraft;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.EnumSkyBlock;

import java.util.BitSet;
import java.util.Iterator;
import java.util.Map;

/** Finds unoccupied positions over verified schematic surfaces. */
final class TorchSurvey {
    private final Iterator<Map.Entry<ChunkPos, BitSet>> chunks;
    private final Map<String, long[]> layout;
    private final PrinterSchematic fullPlacement;
    private Map.Entry<ChunkPos, BitSet> chunk;
    private long[] reserved;
    private int cursor;

    TorchSurvey(Map<ChunkPos, BitSet> confirmed, Map<String, long[]> layout, PrinterSchematic schematic) {
        chunks = confirmed.entrySet().iterator();
        this.layout = layout;
        fullPlacement = DataManager.getRenderLayerRange().getLayerMode() == LayerMode.ALL ? null : schematic;
    }

    boolean scan(Minecraft mc, ConstructionPlan plan) {
        for (int left = 384; left > 0; left--) {
            if (chunk == null) {
                if (!chunks.hasNext()) return true;
                chunk = chunks.next();
                ChunkPos column = chunk.getKey();
                reserved = layout.get(column.x + "," + column.z);
                cursor = 0;
                if (fullPlacement != null) {
                    fullPlacement.prepareAnalysisChunk(column);
                    return false;
                }
            }
            int bit = chunk.getValue().nextSetBit(cursor);
            if (bit < 0) {
                chunk = null;
                continue;
            }
            cursor = bit + 1;
            ChunkPos column = chunk.getKey();
            int top = (bit >>> 8) + 1;
            if (top >= 255) continue;
            int indexAbove = bit + 256;
            if (reserved != null && (indexAbove >>> 6) < reserved.length
                    && (reserved[indexAbove >>> 6] & (1L << (indexAbove & 63))) != 0) continue;
            BlockPos pos = new BlockPos(column.getXStart() + (bit & 15), top,
                    column.getZStart() + ((bit >>> 4) & 15));
            if (fullPlacement != null && !fullPlacement.getWorld().isAirBlock(pos)) continue;
            if (!ConstructionPlan.loaded(mc, pos) || needsTorch(mc, pos)) {
                plan.pending.put(pos, new ConstructionPlan.Target(pos,
                        Blocks.TORCH.getDefaultState().withProperty(BlockTorch.FACING, EnumFacing.UP),
                        new ItemStack(Blocks.TORCH), true));
            }
        }
        return false;
    }

    static boolean needsTorch(Minecraft mc, BlockPos pos) {
        return ConstructionPlan.loaded(mc, pos) && mc.world.isAirBlock(pos) && mc.world.isAirBlock(pos.up())
                && mc.world.getBlockState(pos.down()).isTopSolid() && Blocks.TORCH.canPlaceBlockAt(mc.world, pos)
                && mc.world.getLightFor(EnumSkyBlock.BLOCK, pos) <= 7;
    }
}
