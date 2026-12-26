package fi.dy.masa.litematica.printer;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.printer.schematica.SchematicPrinter;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.malilib.util.InfoUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

public final class PrinterController
{
    public static final PrinterController INSTANCE = new PrinterController();

    private final SchematicPrinter printer = SchematicPrinter.INSTANCE;
    private SchematicPlacement target;
    private Object externalOwner;
    private EntityPlayerSP sampledPlayer;
    private Vec3d playerPosition;
    private boolean targetChanged;
    private int ticks = -1;

    private PrinterController() {}

    public boolean toggle(Minecraft mc)
    {
        if (this.externalOwner != null)
        {
            InfoUtils.printActionbarMessage("nyaitmatica.printerplus.manual_busy");
            return true;
        }
        if (this.printer.isPrinting())
        {
            this.printer.setPrinting(false);
            InfoUtils.printActionbarMessage("litematica.printer.message.off");
            return true;
        }

        if (!PrinterConfig.ENABLED.getBooleanValue())
        {
            InfoUtils.printActionbarMessage("litematica.printer.message.disabled");
            return true;
        }

        SchematicPlacement placement = DataManager.getSchematicPlacementManager().getSelectedSchematicPlacement();
        if (mc.world == null || mc.player == null || placement == null || !placement.isEnabled() ||
                ((this.target != placement || this.targetChanged) && !this.setTarget(placement, mc)))
        {
            InfoUtils.printActionbarMessage("litematica.printer.message.no_placement");
            return true;
        }

        this.sampledPlayer = null;
        this.printer.togglePrinting();
        InfoUtils.printActionbarMessage("litematica.printer.message.on");
        return true;
    }

    /** Reserves the existing printer without taking over a user's manual session. */
    public boolean reserve(Object owner, PrinterSchematic schematic)
    {
        if (this.externalOwner != null || this.printer.isPrinting() || !PrinterConfig.ENABLED.getBooleanValue())
        {
            return false;
        }
        this.stop();
        this.externalOwner = owner;
        this.printer.resetPendingSupportUpdates();
        this.printer.setSchematic(schematic);
        this.printer.setPrinting(true);
        return true;
    }

    public boolean owns(Object owner)
    {
        return this.externalOwner == owner;
    }

    public void release(Object owner)
    {
        if (this.owns(owner))
        {
            this.reset();
        }
    }

    public void invalidate(SchematicPlacement placement)
    {
        this.targetChanged |= this.target == placement;
    }

    public void reset()
    {
        this.externalOwner = null;
        this.stop();
        this.printer.resetPendingSupportUpdates();
        this.ticks = -1;
        this.sampledPlayer = null;
        this.playerPosition = null;
        PrinterConfig.resetSwapSlots();
    }

    private void stop()
    {
        this.printer.setSchematic(null);
        this.target = null;
        this.targetChanged = false;
    }

    private boolean setTarget(SchematicPlacement placement, Minecraft mc)
    {
        PrinterSchematic schematic = PrinterSchematic.create(placement, mc);
        if (schematic == null)
        {
            this.stop();
            return false;
        }

        this.printer.setSchematic(schematic);
        this.target = placement;
        this.targetChanged = false;
        return true;
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event)
    {
        if (event.phase == TickEvent.Phase.START && this.printer.isPrinting())
        {
            EntityPlayerSP player = Minecraft.getMinecraft().player;
            if (player != null)
            {
                this.sampledPlayer = player;
                float partialTicks = event.renderTickTime;
                this.playerPosition = new Vec3d(
                        player.lastTickPosX + (player.posX - player.lastTickPosX) * partialTicks,
                        player.lastTickPosY + (player.posY - player.lastTickPosY) * partialTicks,
                        player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partialTicks);
            }
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event)
    {
        if (event.phase != TickEvent.Phase.END || this.target == null)
        {
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.player == null || !this.target.isEnabled() ||
                this.target != DataManager.getSchematicPlacementManager().getSelectedSchematicPlacement() ||
                !PrinterConfig.ENABLED.getBooleanValue())
        {
            this.stop();
            return;
        }

        if (!this.printer.isPrinting())
        {
            return;
        }

        if (this.targetChanged)
        {
            if (!this.setTarget(this.target, mc))
            {
                return;
            }
            this.printer.setPrinting(true);
        }

        if (!mc.isGamePaused() && this.ticks-- < 0)
        {
            this.ticks = PrinterConfig.PLACE_DELAY.getIntegerValue();
            this.printer.print(mc.world, mc.player, this.sampledPlayer == mc.player
                    ? this.playerPosition : mc.player.getPositionVector());
        }
    }
}
