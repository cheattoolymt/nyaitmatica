package fi.dy.masa.litematica.printer.schematica.registry;

import net.minecraft.block.state.IBlockState;

public interface IOffset {
    float getOffset(IBlockState blockState);
}
