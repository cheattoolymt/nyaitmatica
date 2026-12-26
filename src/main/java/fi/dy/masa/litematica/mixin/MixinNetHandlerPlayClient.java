package fi.dy.masa.litematica.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.util.SchematicWorldRefresher;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.SPacketChunkData;
import net.minecraft.network.play.server.SPacketWindowItems;
import net.minecraft.network.play.server.SPacketConfirmTransaction;
import net.minecraft.network.play.server.SPacketBlockChange;
import net.minecraft.network.play.server.SPacketMultiBlockChange;
import fi.dy.masa.litematica.printerplus.PrinterPlusController;
import net.minecraft.util.math.ChunkPos;

@Mixin(NetHandlerPlayClient.class)
public abstract class MixinNetHandlerPlayClient
{
    @Inject(method = "handleChunkData", at = @At("RETURN"))
    private void onChunkData(SPacketChunkData packetIn, CallbackInfo ci)
    {
        if (Configs.Visuals.ENABLE_RENDERING.getBooleanValue() &&
            Configs.Visuals.ENABLE_SCHEMATIC_RENDERING.getBooleanValue())
        {
            SchematicWorldRefresher.markSchematicChunksForRenderUpdate(new ChunkPos(packetIn.getChunkX(), packetIn.getChunkZ()));
        }
    }

    @Inject(method = "handleWindowItems", at = @At("RETURN"))
    private void printerPlusWindowItems(SPacketWindowItems packet, CallbackInfo ci)
    {
        PrinterPlusController.INSTANCE.inventoryContentsReceived(packet);
    }

    @Inject(method = "handleConfirmTransaction", at = @At("RETURN"))
    private void printerPlusTransaction(SPacketConfirmTransaction packet, CallbackInfo ci)
    {
        PrinterPlusController.INSTANCE.inventoryTransactionReceived(packet);
    }

    @Inject(method = "handleBlockChange", at = @At("RETURN"))
    private void printerPlusBlockChange(SPacketBlockChange packet, CallbackInfo ci)
    {
        PrinterPlusController.INSTANCE.blockUpdateReceived(packet);
    }

    @Inject(method = "handleMultiBlockChange", at = @At("RETURN"))
    private void printerPlusMultiBlockChange(SPacketMultiBlockChange packet, CallbackInfo ci)
    {
        PrinterPlusController.INSTANCE.blockUpdateReceived(packet);
    }
}
