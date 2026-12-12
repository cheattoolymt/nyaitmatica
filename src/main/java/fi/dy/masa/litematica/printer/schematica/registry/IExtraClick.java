package fi.dy.masa.litematica.printer.schematica.registry;

import net.minecraft.block.state.IBlockState;

public interface IExtraClick {
    int getExtraClicks(IBlockState blockState);
}
